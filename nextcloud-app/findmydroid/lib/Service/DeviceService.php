<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Service;

use OCA\FindMyDroid\AppInfo\Application;
use OCA\FindMyDroid\Db\Command;
use OCA\FindMyDroid\Db\CommandMapper;
use OCA\FindMyDroid\Db\Device;
use OCA\FindMyDroid\Db\DeviceMapper;
use OCA\FindMyDroid\Db\Helper;
use OCA\FindMyDroid\Db\HelperMapper;
use OCA\FindMyDroid\Db\Location;
use OCA\FindMyDroid\Db\LocationMapper;
use OCP\AppFramework\Db\DoesNotExistException;
use OCP\AppFramework\Utility\ITimeFactory;
use OCP\ICache;
use OCP\IAppConfig;
use OCP\ICacheFactory;
use OCP\IMemcache;
use OCP\IDBConnection;
use OCP\IURLGenerator;
use OCP\IUserManager;
use OCP\Notification\IManager as INotificationManager;
use OCP\Security\ISecureRandom;

class DeviceService {
	public const ROLE_OWNER = 'owner';
	public const ROLE_HELPER = 'helper';

	/** commands not picked up within this time are dropped */
	public const COMMAND_TTL = 3600;
	public const MAX_RING_SECONDS = 1800;
	public const MAX_TRACK_SECONDS = 3600;
	/** a phone with an always-on connection polls at least this often */
	public const INSTANT_STALE_AFTER = 120;
	/** longest a phone may ask a long-poll to wait; phones work their way up to what the network in between allows */
	public const MAX_POLL_WAIT = 300;
	/** a command handed to the phone that it has not answered is handed over again after this long */
	public const REDELIVER_AFTER = 30;
	/** a pairing code that no phone has used within this time stops working */
	public const PAIRING_TTL = 3600;
	/** most location fixes stored per phone per hour (live tracking sends far fewer) */
	public const MAX_FIXES_PER_HOUR = 3600;
	/** default and range of the admin setting history_days; 0 keeps only the last known position */
	public const DEFAULT_HISTORY_DAYS = 7;
	public const MAX_HISTORY_DAYS = 365;

	private ICache $cache;
	private bool $cacheIsShared;

	public function __construct(
		private DeviceMapper $devices,
		private LocationMapper $locations,
		private CommandMapper $commands,
		private HelperMapper $helpers,
		private IUserManager $userManager,
		private ISecureRandom $random,
		private ITimeFactory $time,
		private IURLGenerator $urlGenerator,
		private INotificationManager $notifications,
		private IDBConnection $db,
		private IAppConfig $appConfig,
		private Audit $audit,
		ICacheFactory $cacheFactory,
	) {
		$this->cache = $cacheFactory->createDistributed(Application::APP_ID);
		$this->cacheIsShared = $cacheFactory->isAvailable();
	}

	// ---------------------------------------------------------------- access

	/**
	 * @return array{0: Device, 1: string} the device and the user's role
	 * @throws NotFoundException when the device does not exist or the user may not see it
	 */
	public function getForUser(int $id, string $uid): array {
		try {
			$device = $this->devices->findById($id);
		} catch (DoesNotExistException) {
			throw new NotFoundException();
		}
		if ($device->getOwnerUid() === $uid) {
			return [$device, self::ROLE_OWNER];
		}
		if ($this->helpers->isHelper($id, $uid)) {
			return [$device, self::ROLE_HELPER];
		}
		throw new NotFoundException();
	}

	/**
	 * The device a phone's token belongs to, or null.
	 * Accepts the current token, or the fresh one last handed to the phone: using the fresh one retires the
	 * old one. A pairing code (a token of a phone that never connected) expires after PAIRING_TTL.
	 */
	public function authenticateDevice(string $token): ?Device {
		if (!preg_match('/^(\d{1,18})\.([A-Za-z0-9]{40})$/', trim($token), $m)) {
			return null;
		}
		try {
			$device = $this->devices->findById((int)$m[1]);
		} catch (DoesNotExistException) {
			return null;
		}
		$given = hash('sha256', $m[2]);
		$current = $device->getTokenHash();
		$next = $device->getNextTokenHash();
		// compare against both every time, so timing doesn't tell which one matched
		$isCurrent = $current !== null && hash_equals($current, $given);
		$isNext = $next !== null && hash_equals($next, $given);
		if ($isNext) {
			$device->setTokenHash($next);
			$device->setNextTokenHash(null);
			$device->setTokenIssuedAt($this->time->getTime());
			return $this->devices->update($device);
		}
		if (!$isCurrent) {
			return null;
		}
		if ($device->getPairedAt() === null) {
			$issued = $device->getTokenIssuedAt();
			if ($issued === null || $this->time->getTime() - $issued > self::PAIRING_TTL) {
				return null; // pairing code expired
			}
		}
		return $device;
	}

	// --------------------------------------------------------------- listing

	public function listForUser(string $uid): array {
		$out = [];
		foreach ($this->devices->findByOwner($uid) as $d) {
			$out[] = $this->serialize($d, self::ROLE_OWNER);
		}
		foreach ($this->devices->findHelpedBy($uid) as $d) {
			$out[] = $this->serialize($d, self::ROLE_HELPER);
		}
		return $out;
	}

	public function serialize(Device $d, string $role): array {
		$now = $this->time->getTime();
		$owner = $this->userManager->get($d->getOwnerUid());
		$data = [
			'id' => $d->getId(),
			'name' => $d->getName(),
			'role' => $role,
			'owner' => $d->getOwnerUid(),
			'ownerName' => $owner?->getDisplayName() ?? $d->getOwnerUid(),
			'paired' => $d->getPairedAt() !== null,
			'model' => $d->getModel(),
			'appVersion' => $d->getAppVersion(),
			'lastContact' => $d->getLastContact(),
			'online' => $d->getInstant() === 1 && $d->getLastContact() !== null
				&& $now - $d->getLastContact() < self::INSTANT_STALE_AFTER,
			'instant' => $d->getInstant() === 1,
			'battery' => $d->getBattery(),
			'charging' => $d->getCharging() === null ? null : $d->getCharging() === 1,
			'ringing' => $d->getRinging() === 1,
			'tracking' => $d->getTrackingUntil() !== null && $d->getTrackingUntil() > $now,
			'trackingUntil' => $d->getTrackingUntil(),
			'lostMode' => $d->getLostMode() === 1,
			'lostMessage' => $d->getLostMessage(),
			'location' => $d->getLastLat() === null ? null : [
				'lat' => $d->getLastLat(),
				'lon' => $d->getLastLon(),
				'acc' => $d->getLastAcc(),
				'time' => $d->getLastFixAt(),
				'provider' => $d->getLastProvider(),
			],
		];
		if ($role === self::ROLE_OWNER) {
			$data['helpers'] = array_map(function (Helper $h) {
				$u = $this->userManager->get($h->getHelperUid());
				return ['uid' => $h->getHelperUid(), 'name' => $u?->getDisplayName() ?? $h->getHelperUid()];
			}, $this->helpers->findByDevice($d->getId()));
		}
		return $data;
	}

	/** @return Location[] */
	public function history(Device $d, int $since): array {
		return $this->locations->findSince($d->getId(), $since);
	}

	public function commandLog(Device $d): array {
		return array_map(function (Command $c) {
			$u = $this->userManager->get($c->getIssuedBy());
			return [
				'id' => $c->getId(),
				'type' => $c->getType(),
				'payload' => $c->payloadArray(),
				'by' => $u?->getDisplayName() ?? $c->getIssuedBy(),
				'status' => $c->getStatus(),
				'result' => $c->getResult(),
				'created' => $c->getCreatedAt(),
				'delivered' => $c->getDeliveredAt(),
				'done' => $c->getDoneAt(),
			];
		}, $this->commands->findRecent($d->getId()));
	}

	// ------------------------------------------------------ device lifecycle

	/** @return array{0: Device, 1: string} the device and its new phone token */
	public function create(string $owner, string $name): array {
		$d = new Device();
		$d->setOwnerUid($owner);
		$d->setName($this->cleanName($name));
		$d->setCreatedAt($this->time->getTime());
		$d = $this->devices->insert($d);
		$token = $this->newToken($d, $owner);
		return [$d, $token];
	}

	/** makes a new pairing code; the phone's old token stops working at once */
	public function newToken(Device $d, string $actor): string {
		$this->audit->log($actor, $d->getPairedAt() === null && $d->getTokenIssuedAt() === null ? 'created a pairing code' : 'made a new pairing code (the old token stops working)', $d);
		$secret = $this->secret();
		$d->setTokenHash(hash('sha256', $secret));
		$d->setNextTokenHash(null);
		$d->setTokenIssuedAt($this->time->getTime());
		$d->setPairedAt(null);
		$this->devices->update($d);
		return $d->getId() . '.' . $secret;
	}

	/**
	 * A fresh token for a phone that asked for one. The current token keeps working until the phone
	 * first uses the fresh one, so a reply lost on the way never locks the phone out.
	 */
	public function rotateToken(Device $d): string {
		$secret = $this->secret();
		$d->setNextTokenHash(hash('sha256', $secret));
		$this->devices->update($d);
		return $d->getId() . '.' . $secret;
	}

	private function secret(): string {
		return $this->random->generate(40, ISecureRandom::CHAR_ALPHANUMERIC);
	}

	public function pairingLink(string $token): string {
		$poll = $this->urlGenerator->linkToRouteAbsolute('findmydroid.device_api.poll');
		$api = preg_replace('#/poll$#', '', $poll) ?? $poll;
		return 'findmydroid://pair?api=' . rawurlencode($api) . '&token=' . rawurlencode($token);
	}

	public function rename(Device $d, string $name): Device {
		$d->setName($this->cleanName($name));
		return $this->devices->update($d);
	}

	/** $actor null: the owner's account is being deleted */
	public function delete(Device $d, ?string $actor = null): void {
		if ($actor !== null) {
			$this->audit->log($actor, 'removed the phone and its history', $d);
		}
		$this->db->beginTransaction();
		try {
			$this->locations->deleteByDevice($d->getId());
			$this->commands->deleteByDevice($d->getId());
			$this->helpers->deleteByDevice($d->getId());
			$this->devices->delete($d);
			$this->db->commit();
		} catch (\Throwable $e) {
			$this->db->rollBack();
			throw $e;
		}
		$n = $this->notifications->createNotification();
		$n->setApp(Application::APP_ID)->setObject('device', (string)$d->getId());
		$this->notifications->markProcessed($n);
	}

	public function deleteAllOfUser(string $uid): void {
		foreach ($this->devices->findByOwner($uid) as $d) {
			$this->delete($d);
		}
		$this->helpers->deleteByHelper($uid);
	}

	// --------------------------------------------------------------- helpers

	/** @throws \InvalidArgumentException */
	public function addHelper(Device $d, string $uid, string $actor): array {
		$user = $this->userManager->get($uid);
		if ($user === null) {
			throw new \InvalidArgumentException('No such user');
		}
		if ($uid === $d->getOwnerUid()) {
			throw new \InvalidArgumentException('The owner can already find this phone');
		}
		if (!$this->helpers->isHelper($d->getId(), $uid)) {
			$h = new Helper();
			$h->setDeviceId($d->getId());
			$h->setHelperUid($uid);
			$h->setCreatedAt($this->time->getTime());
			$this->helpers->insert($h);
			$this->notify($uid, $d, 'helper_added', ['actor' => $actor]);
			$this->audit->log($actor, 'added helper ' . $uid, $d);
		}
		return ['uid' => $uid, 'name' => $user->getDisplayName()];
	}

	public function removeHelper(Device $d, string $uid, string $actor): void {
		$this->audit->log($actor, 'removed helper ' . $uid, $d);
		$this->helpers->deleteOne($d->getId(), $uid);
		$n = $this->notifications->createNotification();
		$n->setApp(Application::APP_ID)->setUser($uid)->setObject('device', (string)$d->getId());
		$this->notifications->markProcessed($n);
	}

	// -------------------------------------------------------------- commands

	public function ring(Device $d, string $actor, int $seconds, string $message): Command {
		$seconds = max(10, min(self::MAX_RING_SECONDS, $seconds));
		return $this->issue($d, 'ring', ['seconds' => $seconds, 'message' => $this->cleanMessage($message)], $actor);
	}

	public function stopRing(Device $d, string $actor): Command {
		$this->expirePendingOfType($d, 'ring');
		return $this->issue($d, 'stop', [], $actor);
	}

	public function track(Device $d, string $actor, int $seconds): Command {
		$seconds = max(0, min(self::MAX_TRACK_SECONDS, $seconds));
		if ($seconds === 0) {
			$this->expirePendingOfType($d, 'track');
		}
		return $this->issue($d, 'track', ['seconds' => $seconds], $actor);
	}

	public function setLostMode(Device $d, bool $on, string $message, string $actor): Device {
		$this->audit->log($actor, $on ? 'turned on lost mode' : 'turned off lost mode', $d);
		$d->setLostMode($on ? 1 : 0);
		$d->setLostMessage($on ? $this->cleanMessage($message) : null);
		$d = $this->devices->update($d);
		$this->wake($d);
		if ($actor !== $d->getOwnerUid()) {
			$this->notify($d->getOwnerUid(), $d, $on ? 'lost_on' : 'lost_off', ['actor' => $actor]);
		}
		return $d;
	}

	private function issue(Device $d, string $type, array $payload, string $actor): Command {
		$c = new Command();
		$c->setDeviceId($d->getId());
		$c->setType($type);
		$c->setPayload(json_encode($payload, JSON_THROW_ON_ERROR));
		$c->setIssuedBy($actor);
		$c->setStatus(Command::STATUS_PENDING);
		$c->setCreatedAt($this->time->getTime());
		$c = $this->commands->insert($c);
		$this->wake($d);
		$this->audit->log($actor, 'sent command ' . $type, $d, $payload === [] ? [] : ['details' => json_encode(array_diff_key($payload, ['message' => 1]), JSON_THROW_ON_ERROR)]);
		if ($actor !== $d->getOwnerUid() && in_array($type, ['ring', 'track'], true)) {
			$this->notify($d->getOwnerUid(), $d, $type, ['actor' => $actor]);
		}
		return $c;
	}

	/** also covers commands handed over but never answered: they must not be handed over again after a stop */
	private function expirePendingOfType(Device $d, string $type): void {
		$now = $this->time->getTime();
		$open = array_merge(
			$this->commands->findPending($d->getId()),
			$this->commands->findUnanswered($d->getId(), $now + 1, $now - self::COMMAND_TTL),
		);
		foreach ($open as $c) {
			if ($c->getType() === $type) {
				$c->setStatus(Command::STATUS_EXPIRED);
				$c->setResult($c->getDeliveredAt() === null ? 'Cancelled before the phone picked it up' : 'Cancelled before the phone answered');
				$this->commands->update($c);
			}
		}
	}

	// ------------------------------------------------------- phone side (API)

	private function wakeKey(Device $d): string {
		return 'wake-' . $d->getId();
	}

	/** tells a waiting long-poll of this phone that there is something new */
	public function wake(Device $d): void {
		$this->cache->set($this->wakeKey($d), uniqid('', true), 300);
	}

	/** a phone (re)connects; with $rotate it gets a fresh token in the reply, as "token" */
	public function hello(Device $d, array $info, bool $rotate = false): array {
		$firstContact = $d->getPairedAt() === null;
		if ($firstContact) {
			$d->setPairedAt($this->time->getTime());
		}
		$this->applyInfo($d, $info);
		$d->setLastContact($this->time->getTime());
		$this->devices->update($d);
		if ($firstContact) {
			// tell the owner, so a pairing they didn't make stands out
			$this->notify($d->getOwnerUid(), $d, 'paired', ['model' => (string)($d->getModel() ?? '')]);
			$this->audit->log('phone', 'paired', $d, ['model' => $d->getModel() ?? 'unknown']);
		}
		$state = $this->phoneState($d);
		if ($rotate) {
			$state['token'] = $this->rotateToken($d);
		}
		return $state;
	}

	public function historyDays(): int {
		$days = $this->appConfig->getValueInt(Application::APP_ID, 'history_days', self::DEFAULT_HISTORY_DAYS);
		return max(0, min(self::MAX_HISTORY_DAYS, $days));
	}

	/** how many more fixes this phone may store this hour; counts them as used */
	private function takeFixBudget(Device $d, int $wanted, int $now): int {
		if ($wanted <= 0) {
			return 0;
		}
		if ($this->cacheIsShared && $this->cache instanceof IMemcache) {
			$key = 'fixes-' . $d->getId() . '-' . intdiv($now, 3600);
			$used = $this->cache->inc($key, $wanted);
			if (is_int($used)) {
				if ($used === $wanted) {
					$this->cache->set($key, $used, 3700); // first use this hour: give the counter an expiry
				}
				return max(0, min($wanted, self::MAX_FIXES_PER_HOUR - ($used - $wanted)));
			}
		}
		$used = $this->locations->countReceivedSince($d->getId(), $now - 3600);
		return max(0, min($wanted, self::MAX_FIXES_PER_HOUR - $used));
	}

	/**
	 * A phone reports: locations, battery, ringing state, and results of commands it ran.
	 * Returns its current state and any waiting commands.
	 */
	public function report(Device $d, array $data): array {
		$now = $this->time->getTime();
		$this->applyInfo($d, $data);

		$fixes = is_array($data['locations'] ?? null) ? array_slice($data['locations'], -500) : [];
		$days = $this->historyDays();
		// fixes older than the history window would be pruned within the hour anyway; with no history, keep the newest only
		$oldest = $now - max(1, $days) * 86400;
		$valid = [];
		$newest = null;
		foreach ($fixes as $fix) {
			$loc = $this->toLocation($d, $fix, $now);
			if ($loc === null) {
				continue;
			}
			if ($newest === null || $loc->getFixAt() >= $newest->getFixAt()) {
				$newest = $loc;
			}
			if ($loc->getFixAt() >= $oldest) {
				$valid[] = $loc;
			}
		}
		if ($days > 0 && $valid !== []) {
			// keep the newest fixes when over budget
			usort($valid, static fn (Location $a, Location $b) => $b->getFixAt() <=> $a->getFixAt());
			foreach (array_slice($valid, 0, $this->takeFixBudget($d, count($valid), $now)) as $loc) {
				$this->locations->insert($loc);
			}
		}
		if ($newest !== null && ($d->getLastFixAt() === null || $newest->getFixAt() >= $d->getLastFixAt())) {
			$d->setLastLat($newest->getLat());
			$d->setLastLon($newest->getLon());
			$d->setLastAcc($newest->getAcc());
			$d->setLastFixAt($newest->getFixAt());
			$d->setLastProvider($newest->getProvider());
		}

		foreach ((is_array($data['results'] ?? null) ? $data['results'] : []) as $r) {
			if (!is_array($r) || !isset($r['id'])) {
				continue;
			}
			$c = $this->commands->findForDevice((int)$r['id'], $d->getId());
			if ($c === null) {
				continue;
			}
			$status = ($r['status'] ?? '') === 'failed' ? Command::STATUS_FAILED : Command::STATUS_DONE;
			$c->setStatus($status);
			$c->setResult(isset($r['message']) ? mb_substr((string)$r['message'], 0, 250) : null);
			$c->setDoneAt($now);
			$this->commands->update($c);
		}

		$d->setLastContact($now);
		$this->devices->update($d);
		return $this->phoneState($d);
	}

	/**
	 * Long-poll: waits up to $wait seconds for a command or state change for this phone.
	 * Checks the shared cache three times a second and the database every 10 seconds.
	 * A sleeping phone asks for long waits (minutes), so that it is woken only when there is something to do.
	 */
	public function poll(Device $d, int $wait, bool $instant): array {
		$wait = max(0, min(self::MAX_POLL_WAIT, $wait));
		$d->setLastContact($this->time->getTime());
		$d->setInstant($instant ? 1 : 0);
		$this->devices->update($d);

		$key = $this->wakeKey($d);
		$seen = $this->cache->get($key);
		// one long-poll per phone: a newer one ends this one, so a phone (or a stolen token) can't hold many PHP workers
		$pollKey = 'poll-' . $d->getId();
		$me = $this->secret();
		if ($this->cacheIsShared) {
			$this->cache->set($pollKey, $me, $wait + 120);
		}
		// without a shared cache (Redis/Valkey) fall back to asking the database every 2 seconds
		$dbEvery = $this->cacheIsShared ? 10.0 : 2.0;
		$start = microtime(true);
		$deadline = $start + (float)$wait;
		$lastDbCheck = 0.0;
		$lastTouch = $start;
		$replaced = false;
		while (true) {
			if ($this->cache->get($key) !== $seen) {
				break;
			}
			if ($this->cacheIsShared && $this->cache->get($pollKey) !== $me) {
				$replaced = true; // a newer poll from this phone took over
				break;
			}
			$t = microtime(true);
			if ($t - $lastDbCheck >= $dbEvery) {
				if ($this->hasPending($d)) {
					break;
				}
				$lastDbCheck = $t;
			}
			if ($t >= $deadline) {
				break;
			}
			if ($t - $lastTouch >= 60.0) {
				// the phone is still waiting on this connection: keep it shown as online during a long wait
				$this->devices->touch($d->getId(), $this->time->getTime());
				$lastTouch = $t;
			}
			usleep(300000);
		}
		// reload: lost mode may have changed while we waited
		try {
			$d = $this->devices->findById($d->getId());
		} catch (DoesNotExistException) {
			return ['deleted' => true];
		}
		// the phone has moved on to a newer connection, so this answer goes nowhere: commands stay for the newer one
		return $this->phoneState($d, !$replaced);
	}

	private function hasPending(Device $d): bool {
		return count($this->commands->findPending($d->getId())) > 0 || count($this->unanswered($d)) > 0;
	}

	/**
	 * Commands that were handed to the phone a while ago and never answered. The answer may have been lost on the
	 * way (a connection that died unnoticed while the phone slept), so they are handed over again.
	 * A phone app from 1.7.0 runs a command once, however often it receives it; an older one acts on it again,
	 * which for a ring or a sharing request that got no answer is what was asked for.
	 *
	 * @return Command[]
	 */
	private function unanswered(Device $d): array {
		$now = $this->time->getTime();
		return $this->commands->findUnanswered($d->getId(), $now - self::REDELIVER_AFTER, $now - self::COMMAND_TTL);
	}

	/** state + waiting commands, marking those commands delivered */
	private function phoneState(Device $d, bool $withCommands = true): array {
		$now = $this->time->getTime();
		$commands = [];
		$waiting = $withCommands ? array_merge($this->unanswered($d), $this->commands->findPending($d->getId())) : [];
		usort($waiting, static fn (Command $a, Command $b) => $a->getId() <=> $b->getId());
		foreach ($waiting as $c) {
			if ($c->getCreatedAt() < $now - self::COMMAND_TTL) {
				$c->setStatus(Command::STATUS_EXPIRED);
				$this->commands->update($c);
				continue;
			}
			$first = $c->getDeliveredAt() === null;
			$c->setStatus(Command::STATUS_DELIVERED);
			$c->setDeliveredAt($now);
			$this->commands->update($c);
			$commands[] = ['id' => $c->getId(), 'type' => $c->getType()] + $c->payloadArray();
			// handing a command over again must not start the sharing time again
			if ($c->getType() === 'track' && $first) {
				$secs = (int)($c->payloadArray()['seconds'] ?? 0);
				$d->setTrackingUntil($secs > 0 ? $now + $secs : null);
				$this->devices->update($d);
			}
		}
		$owner = $this->userManager->get($d->getOwnerUid());
		return [
			'device' => ['id' => $d->getId(), 'name' => $d->getName(), 'owner' => $owner?->getDisplayName() ?? $d->getOwnerUid()],
			'lostMode' => $d->getLostMode() === 1,
			'lostMessage' => $d->getLostMessage(),
			'commands' => $commands,
			'serverTime' => $now,
		];
	}

	private function applyInfo(Device $d, array $info): void {
		if (isset($info['model']) && is_string($info['model'])) {
			$d->setModel(mb_substr($info['model'], 0, 128));
		}
		if (isset($info['appVersion']) && is_string($info['appVersion'])) {
			$d->setAppVersion(mb_substr($info['appVersion'], 0, 32));
		}
		if (isset($info['battery']) && is_numeric($info['battery'])) {
			$d->setBattery(max(0, min(100, (int)$info['battery'])));
		}
		if (array_key_exists('charging', $info) && is_bool($info['charging'])) {
			$d->setCharging($info['charging'] ? 1 : 0);
		}
		if (array_key_exists('ringing', $info) && is_bool($info['ringing'])) {
			$d->setRinging($info['ringing'] ? 1 : 0);
		}
		if (array_key_exists('instant', $info) && is_bool($info['instant'])) {
			$d->setInstant($info['instant'] ? 1 : 0);
		}
		if (array_key_exists('tracking', $info) && $info['tracking'] === false) {
			$d->setTrackingUntil(null);
		}
	}

	private function toLocation(Device $d, mixed $fix, int $now): ?Location {
		if (!is_array($fix) || !is_numeric($fix['lat'] ?? null) || !is_numeric($fix['lon'] ?? null)) {
			return null;
		}
		$lat = (float)$fix['lat'];
		$lon = (float)$fix['lon'];
		if ($lat < -90 || $lat > 90 || $lon < -180 || $lon > 180) {
			return null;
		}
		$time = is_numeric($fix['time'] ?? null) ? (int)$fix['time'] : $now;
		if ($time > $now + 300) {
			$time = $now; // phone clock ahead; don't let it pin "latest"
		}
		$num = static fn ($v) => is_numeric($v) ? (float)$v : null;
		$l = new Location();
		$l->setDeviceId($d->getId());
		$l->setLat($lat);
		$l->setLon($lon);
		$l->setAcc($num($fix['acc'] ?? null));
		$l->setAlt($num($fix['alt'] ?? null));
		$l->setSpeed($num($fix['speed'] ?? null));
		$l->setBearing($num($fix['bearing'] ?? null));
		$l->setProvider(isset($fix['provider']) ? mb_substr((string)$fix['provider'], 0, 16) : null);
		$l->setBattery(is_numeric($fix['battery'] ?? null) ? (int)$fix['battery'] : $d->getBattery());
		$l->setFixAt($time);
		$l->setReceivedAt($now);
		return $l;
	}

	// ----------------------------------------------------------------- misc

	private function notify(string $uid, Device $d, string $subject, array $params): void {
		$n = $this->notifications->createNotification();
		$n->setApp(Application::APP_ID)
			->setUser($uid)
			->setDateTime(new \DateTime())
			->setObject('device', (string)$d->getId())
			->setSubject($subject, $params + ['device' => $d->getName(), 'deviceId' => $d->getId()]);
		$this->notifications->notify($n);
	}

	private function cleanName(string $name): string {
		$name = trim(preg_replace('/\s+/u', ' ', $name) ?? '');
		if ($name === '') {
			throw new \InvalidArgumentException('A name is needed');
		}
		return mb_substr($name, 0, 128);
	}

	private function cleanMessage(string $m): string {
		return mb_substr(trim($m), 0, 500);
	}
}
