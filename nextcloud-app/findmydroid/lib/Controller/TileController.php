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
	#[UserRateLimit(limit: 3000, period: 300)]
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
				return $this->png($cached->getContent());
			}
		} catch (NotFoundException) {
		}

		$template = $this->appConfig->getValueString(Application::APP_ID, 'tile_url', PageController::DEFAULT_TILES);
		$url = str_replace(['{z}', '{x}', '{y}', '{s}', '{r}'], [(string)$z, (string)$x, (string)$y, ['a', 'b', 'c'][random_int(0, 2)], ''], $template);
		try {
			$res = $this->clientService->newClient()->get($url, [
				'timeout' => 10,
				'headers' => ['User-Agent' => self::USER_AGENT, 'Accept' => 'image/png,image/*'],
				// tile_url is set by the admin and may point at a tile server on the local network
				'nextcloud' => ['allow_local_address' => true],
			]);
			$body = (string)$res->getBody();
			if ($body === '') {
				throw new \RuntimeException('empty tile');
			}
			try {
				$cached ??= $folder->newFile($name);
				$cached->putContent($body);
			} catch (\Throwable $e) {
				$this->logger->warning('Find My Droid: could not cache map tile: ' . $e->getMessage());
			}
			return $this->png($body);
		} catch (\Throwable $e) {
			$this->logger->warning('Find My Droid: map tile server error for ' . $name . ': ' . $e->getMessage());
			if ($cached !== null) {
				return $this->png($cached->getContent()); // stale is better than nothing
			}
			return new DataDisplayResponse('', Http::STATUS_BAD_GATEWAY);
		}
	}

	private function png(string $data): DataDisplayResponse {
		$r = new DataDisplayResponse($data, Http::STATUS_OK, ['Content-Type' => 'image/png']);
		$r->cacheFor(86400);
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
