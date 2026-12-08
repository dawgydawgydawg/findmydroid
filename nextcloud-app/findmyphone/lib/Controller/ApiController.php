<?php

declare(strict_types=1);

namespace OCA\FindMyPhone\Controller;

use OCA\FindMyPhone\AppInfo\Application;
use OCA\FindMyPhone\Service\DeviceService;
use OCA\FindMyPhone\Service\NotFoundException;
use OCP\AppFramework\Controller;
use OCP\AppFramework\Http;
use OCP\AppFramework\Http\Attribute\NoAdminRequired;
use OCP\AppFramework\Http\Attribute\UserRateLimit;
use OCP\AppFramework\Http\JSONResponse;
use OCP\AppFramework\Utility\ITimeFactory;
use OCP\IGroupManager;
use OCP\IRequest;
use OCP\IUser;
use OCP\IUserManager;
use OCP\IUserSession;
use OCP\Share\IManager as IShareManager;

class ApiController extends Controller {
	public function __construct(
		IRequest $request,
		private DeviceService $service,
		private IUserSession $userSession,
		private IUserManager $userManager,
		private IGroupManager $groupManager,
		private IShareManager $shareManager,
		private ITimeFactory $time,
	) {
		parent::__construct(Application::APP_ID, $request);
	}

	private function uid(): string {
		return $this->userSession->getUser()?->getUID() ?? '';
	}

	/** runs $fn with the device if the user may see it; owner-only when $ownerOnly */
	private function withDevice(int $id, bool $ownerOnly, callable $fn): JSONResponse {
		try {
			[$device, $role] = $this->service->getForUser($id, $this->uid());
		} catch (NotFoundException) {
			return new JSONResponse(['error' => 'Phone not found'], Http::STATUS_NOT_FOUND);
		}
		if ($ownerOnly && $role !== DeviceService::ROLE_OWNER) {
			return new JSONResponse(['error' => 'Only the owner can do this'], Http::STATUS_FORBIDDEN);
		}
		try {
			$result = $fn($device, $role);
		} catch (\InvalidArgumentException $e) {
			return new JSONResponse(['error' => $e->getMessage()], Http::STATUS_BAD_REQUEST);
		}
		return $result instanceof JSONResponse ? $result : new JSONResponse($result);
	}

	#[NoAdminRequired]
	public function listDevices(): JSONResponse {
		return new JSONResponse(['devices' => $this->service->listForUser($this->uid()), 'serverTime' => $this->time->getTime()]);
	}

	#[NoAdminRequired]
	#[UserRateLimit(limit: 20, period: 3600)]
	public function createDevice(string $name = ''): JSONResponse {
		try {
			[$device, $token] = $this->service->create($this->uid(), $name);
		} catch (\InvalidArgumentException $e) {
			return new JSONResponse(['error' => $e->getMessage()], Http::STATUS_BAD_REQUEST);
		}
		return new JSONResponse([
			'device' => $this->service->serialize($device, DeviceService::ROLE_OWNER),
			'pairing' => ['token' => $token, 'link' => $this->service->pairingLink($token)],
		]);
	}

	#[NoAdminRequired]
	public function renameDevice(int $id, string $name = ''): JSONResponse {
		return $this->withDevice($id, true, fn ($d) => $this->service->serialize($this->service->rename($d, $name), DeviceService::ROLE_OWNER));
	}

	#[NoAdminRequired]
	public function deleteDevice(int $id): JSONResponse {
		return $this->withDevice($id, true, function ($d) {
			$this->service->delete($d);
			return ['ok' => true];
		});
	}

	#[NoAdminRequired]
	#[UserRateLimit(limit: 20, period: 3600)]
	public function newPairing(int $id): JSONResponse {
		return $this->withDevice($id, true, function ($d) {
			$token = $this->service->newToken($d);
			return ['pairing' => ['token' => $token, 'link' => $this->service->pairingLink($token)]];
		});
	}

	#[NoAdminRequired]
	public function history(int $id, int $since = 0, int $hours = 24): JSONResponse {
		return $this->withDevice($id, false, function ($d) use ($since, $hours) {
			$from = max($since, $this->time->getTime() - max(1, min(24 * 30, $hours)) * 3600);
			return ['locations' => $this->service->history($d, $from)];
		});
	}

	#[NoAdminRequired]
	public function commandLog(int $id): JSONResponse {
		return $this->withDevice($id, false, fn ($d) => ['commands' => $this->service->commandLog($d)]);
	}

	#[NoAdminRequired]
	#[UserRateLimit(limit: 60, period: 600)]
	public function ring(int $id, int $seconds = 300, string $message = ''): JSONResponse {
		return $this->withDevice($id, false, fn ($d) => ['command' => $this->service->ring($d, $this->uid(), $seconds, $message)->getId()]);
	}

	#[NoAdminRequired]
	public function stop(int $id): JSONResponse {
		return $this->withDevice($id, false, fn ($d) => ['command' => $this->service->stopRing($d, $this->uid())->getId()]);
	}

	#[NoAdminRequired]
	#[UserRateLimit(limit: 60, period: 600)]
	public function locate(int $id, int $seconds = 600): JSONResponse {
		return $this->withDevice($id, false, fn ($d) => ['command' => $this->service->track($d, $this->uid(), $seconds)->getId()]);
	}

	#[NoAdminRequired]
	public function lostMode(int $id, bool $enabled = true, string $message = ''): JSONResponse {
		return $this->withDevice($id, false, function ($d, $role) use ($enabled, $message) {
			$d = $this->service->setLostMode($d, $enabled, $message, $this->uid());
			return $this->service->serialize($d, $role);
		});
	}

	#[NoAdminRequired]
	public function addHelper(int $id, string $uid = ''): JSONResponse {
		return $this->withDevice($id, true, fn ($d) => $this->service->addHelper($d, $uid, $this->uid()));
	}

	/** the owner removes a helper, or a helper removes themselves */
	#[NoAdminRequired]
	public function removeHelper(int $id, string $uid): JSONResponse {
		return $this->withDevice($id, false, function ($d, $role) use ($uid) {
			if ($role !== DeviceService::ROLE_OWNER && $uid !== $this->uid()) {
				return new JSONResponse(['error' => 'Only the owner can do this'], Http::STATUS_FORBIDDEN);
			}
			$this->service->removeHelper($d, $uid);
			return ['ok' => true];
		});
	}

	/** people to pick as helpers; follows the server's sharing rules (group-only sharing) */
	#[NoAdminRequired]
	public function searchUsers(string $search = ''): JSONResponse {
		$me = $this->userSession->getUser();
		$search = trim($search);
		if ($me === null || mb_strlen($search) < 1) {
			return new JSONResponse(['users' => []]);
		}
		$found = $this->userManager->searchDisplayName($search, 20);
		if ($this->shareManager->shareWithGroupMembersOnly()) {
			$mine = $this->groupManager->getUserGroupIds($me);
			$found = array_filter($found, fn (IUser $u) => count(array_intersect($mine, $this->groupManager->getUserGroupIds($u))) > 0);
		}
		$out = [];
		foreach ($found as $u) {
			if ($u->getUID() === $me->getUID() || !$u->isEnabled()) {
				continue;
			}
			$out[] = ['uid' => $u->getUID(), 'name' => $u->getDisplayName()];
			if (count($out) >= 10) {
				break;
			}
		}
		return new JSONResponse(['users' => $out]);
	}
}
