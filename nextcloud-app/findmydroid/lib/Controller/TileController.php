<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Controller;

use OCA\FindMyDroid\AppInfo\Application;
use OCP\AppFramework\Controller;
use OCP\AppFramework\Http;
use OCP\AppFramework\Http\Attribute\NoAdminRequired;
use OCP\AppFramework\Http\Attribute\NoCSRFRequired;
use OCP\AppFramework\Http\Attribute\UserRateLimit;
use OCP\AppFramework\Http\DataDisplayResponse;
use OCP\AppFramework\Http\Response;
use OCP\Files\IAppData;
use OCP\Files\NotFoundException;
use OCP\Files\SimpleFS\ISimpleFolder;
use OCP\Http\Client\IClientService;
use OCP\IAppConfig;
use OCP\IRequest;
use OCP\ISession;
use Psr\Log\LoggerInterface;

/**
 * Map tiles fetched by this server and cached in app data, so the browser only talks to Nextcloud:
 * the tile server never sees the viewer's IP or Referer (and cannot block them for a missing one).
 */
class TileController extends Controller {
	/** refetch a cached tile after this long (OSM tile policy asks for at least 7 days of caching) */
	public const MAX_AGE = 7 * 86400;
	/** cached tiles not used for this long are deleted by the cleanup job */
	public const KEEP = 60 * 86400;
	public const FOLDER = 'tiles';
	/** a tile larger than this is refused (real tiles are 5-50 KB) */
	public const MAX_BYTES = 512 * 1024;
	/** most tiles kept in the cache; the hourly cleanup job deletes the oldest above this */
	public const MAX_CACHED = 20000;
	public const USER_AGENT = 'FindMyDroid-Nextcloud/1.0 (+https://github.com/dawgydawgydawg/findmydroid)';

	public function __construct(
		IRequest $request,
		private IAppData $appData,
		private IClientService $clientService,
		private IAppConfig $appConfig,
		private ISession $session,
		private LoggerInterface $logger,
	) {
		parent::__construct(Application::APP_ID, $request);
	}

	#[NoAdminRequired]
	#[NoCSRFRequired]
	#[UserRateLimit(limit: 1200, period: 300)]
	public function tile(int $z, int $x, int $y): Response {
		$this->session->close();
		if ($z < 0 || $z > 19 || $x < 0 || $y < 0 || $x >= (1 << $z) || $y >= (1 << $z)) {
			return new DataDisplayResponse('', Http::STATUS_NOT_FOUND);
		}
		$name = "$z-$x-$y.png";
		$folder = $this->folder();
		$cached = null;
		try {
			$cached = $folder->getFile($name);
			if (time() - $cached->getMTime() < self::MAX_AGE) {
				return $this->image($cached->getContent());
			}
		} catch (NotFoundException) {
		}

		$template = $this->appConfig->getValueString(Application::APP_ID, 'tile_url', PageController::DEFAULT_TILES);
		$url = str_replace(['{z}', '{x}', '{y}', '{s}', '{r}'], [(string)$z, (string)$x, (string)$y, ['a', 'b', 'c'][random_int(0, 2)], ''], $template);
		try {
			$res = $this->clientService->newClient()->get($url, [
				'timeout' => 10,
				'stream' => true,
				'headers' => ['User-Agent' => self::USER_AGENT, 'Accept' => 'image/png,image/*'],
				// only when the admin opts in may tile_url point at the local network (otherwise Nextcloud
				// refuses local and private addresses, also after redirects)
				'nextcloud' => ['allow_local_address' => $this->appConfig->getValueBool(Application::APP_ID, 'tile_allow_local', false)],
			]);
			$stream = $res->getBody();
			if ($stream === null) {
				throw new \RuntimeException('empty answer');
			}
			$body = $this->readLimited($stream);
			if (self::imageType($body) === null) {
				throw new \RuntimeException('not a PNG, JPEG or WebP image');
			}
			try {
				$cached ??= $folder->newFile($name);
				$cached->putContent($body);
			} catch (\Throwable $e) {
				$this->logger->warning('Find My Droid: could not cache map tile: ' . $e->getMessage());
			}
			return $this->image($body);
		} catch (\Throwable $e) {
			$this->logger->warning('Find My Droid: map tile server error for ' . $name . ': ' . $e->getMessage());
			if ($cached !== null) {
				return $this->image($cached->getContent()); // stale is better than nothing
			}
			return new DataDisplayResponse('', Http::STATUS_BAD_GATEWAY);
		}
	}

	/** @param resource|string $body */
	private function readLimited($body): string {
		if (is_string($body)) {
			$data = $body;
		} else {
			$data = '';
			while (!feof($body) && strlen($data) <= self::MAX_BYTES) {
				$chunk = fread($body, 65536);
				if ($chunk === false) {
					break;
				}
				$data .= $chunk;
			}
			fclose($body);
		}
		if (strlen($data) > self::MAX_BYTES) {
			throw new \RuntimeException('tile larger than ' . self::MAX_BYTES . ' bytes');
		}
		return $data;
	}

	/** the image type from its first bytes (never trusts the tile server's Content-Type) */
	public static function imageType(string $data): ?string {
		if (str_starts_with($data, "\x89PNG\r\n\x1a\n")) {
			return 'image/png';
		}
		if (str_starts_with($data, "\xFF\xD8\xFF")) {
			return 'image/jpeg';
		}
		if (strlen($data) >= 12 && str_starts_with($data, 'RIFF') && substr($data, 8, 4) === 'WEBP') {
			return 'image/webp';
		}
		return null;
	}

	private function image(string $data): DataDisplayResponse {
		$type = self::imageType($data);
		if ($type === null) {
			return new DataDisplayResponse('', Http::STATUS_BAD_GATEWAY);
		}
		$r = new DataDisplayResponse($data, Http::STATUS_OK, ['Content-Type' => $type]);
		// Cache in the browser for as long as we keep tiles server-side (7 days), so a
		// pan-back or revisit does not re-hit Nextcloud (each tile request is a full
		// app+DB bootstrap, which under load can exhaust Apache workers / DB connections).
		$r->cacheFor(604800);
		return $r;
	}

	private function folder(): ISimpleFolder {
		try {
			return $this->appData->getFolder(self::FOLDER);
		} catch (NotFoundException) {
			return $this->appData->newFolder(self::FOLDER);
		}
	}
}
