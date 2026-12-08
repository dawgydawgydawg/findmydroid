<?php

declare(strict_types=1);

namespace OCA\FindMyPhone\Controller;

use OCA\FindMyPhone\AppInfo\Application;
use OCP\AppFramework\Controller;
use OCP\AppFramework\Http\Attribute\NoAdminRequired;
use OCP\AppFramework\Http;
use OCP\AppFramework\Http\Attribute\NoCSRFRequired;
use OCP\AppFramework\Http\Attribute\PublicPage;
use OCP\AppFramework\Http\DataResponse;
use OCP\AppFramework\Http\Response;
use OCP\AppFramework\Http\StreamResponse;
use OCP\App\IAppManager;
use OCP\AppFramework\Http\ContentSecurityPolicy;
use OCP\AppFramework\Http\TemplateResponse;
use OCP\IAppConfig;
use OCP\IRequest;
use OCP\IURLGenerator;
use OCP\IUserSession;
use OCP\Util;

class PageController extends Controller {
	public const DEFAULT_TILES = 'https://tile.openstreetmap.org/{z}/{x}/{y}.png';

	public function __construct(
		IRequest $request,
		private IUserSession $userSession,
		private IAppConfig $appConfig,
		private IAppManager $appManager,
		private IURLGenerator $urlGenerator,
	) {
		parent::__construct(Application::APP_ID, $request);
	}

	#[NoAdminRequired]
	#[NoCSRFRequired]
	public function index(): TemplateResponse {
		$tiles = $this->appConfig->getValueString(Application::APP_ID, 'tile_url', self::DEFAULT_TILES);
		$attribution = $this->appConfig->getValueString(Application::APP_ID, 'tile_attribution', '© OpenStreetMap contributors');
		// default: tiles come through this server (TileController); tile_proxy=false makes the browser fetch them directly
		$proxy = $this->appConfig->getValueBool(Application::APP_ID, 'tile_proxy', true);
		$browserTiles = $proxy
			? rtrim($this->urlGenerator->linkToRoute('findmyphone.page.index'), '/') . '/tiles/{z}/{x}/{y}.png'
			: $tiles;

		Util::addStyle(Application::APP_ID, 'leaflet');
		Util::addStyle(Application::APP_ID, 'main');
		Util::addScript(Application::APP_ID, 'leaflet');
		Util::addScript(Application::APP_ID, 'qrcode');
		Util::addScript(Application::APP_ID, 'main');

		$response = new TemplateResponse(Application::APP_ID, 'main', [
			'uid' => $this->userSession->getUser()?->getUID() ?? '',
			'tiles' => $browserTiles,
			'attribution' => $attribution,
		]);

		$csp = new ContentSecurityPolicy();
		if (!$proxy) {
			$host = parse_url($tiles, PHP_URL_SCHEME) . '://' . str_replace(['{s}.', '{s}'], ['*.', '*'], (string)parse_url($tiles, PHP_URL_HOST));
			$csp->addAllowedImageDomain($host);
		}
		$csp->addAllowedImageDomain('data:');
		$csp->addAllowedImageDomain('blob:');
		$response->setContentSecurityPolicy($csp);
		return $response;
	}

	/** the companion app, bundled with this Nextcloud app (no login: the phone downloads it before it is set up) */
	#[PublicPage]
	#[NoCSRFRequired]
	public function apk(): Response {
		$path = $this->appManager->getAppPath(Application::APP_ID) . '/apk/findmyphone.apk';
		if (!is_file($path)) {
			return new DataResponse(['error' => 'The phone app is not bundled on this server'], Http::STATUS_NOT_FOUND);
		}
		$r = new StreamResponse($path);
		$r->addHeader('Content-Type', 'application/vnd.android.package-archive');
		$r->addHeader('Content-Disposition', 'attachment; filename="findmyphone.apk"');
		$r->addHeader('Content-Length', (string)filesize($path));
		return $r;
	}
}
