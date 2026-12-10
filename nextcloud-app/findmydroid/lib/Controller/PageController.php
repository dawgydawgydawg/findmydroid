<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Controller;

use OCA\FindMyDroid\AppInfo\Application;
use OCP\AppFramework\Controller;
use OCP\AppFramework\Http\Attribute\NoAdminRequired;
use OCP\AppFramework\Http\Attribute\NoCSRFRequired;
use OCP\AppFramework\Http\Attribute\PublicPage;
use OCP\AppFramework\Http\RedirectResponse;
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
	/** used when no APK is bundled with this app (app store installs) */
	public const DEFAULT_APK_URL = 'https://github.com/dawgydawgydawg/findmydroid/releases/latest/download/findmydroid.apk';
	/** project and store pages shown in the sidebar; fill in a store page once the listing is live, null hides it */
	public const LINK_GITHUB = 'https://github.com/dawgydawgydawg/findmydroid';
	public const LINK_FDROID = null; // 'https://f-droid.org/packages/io.github.dawgydawgydawg.findmydroid/'
	public const LINK_NEXTCLOUD_STORE = 'https://apps.nextcloud.com/apps/findmydroid';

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
			? rtrim($this->urlGenerator->linkToRoute('findmydroid.page.index'), '/') . '/tiles/{z}/{x}/{y}.png'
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
			'links' => [
				'github' => self::LINK_GITHUB,
				'fdroid' => self::LINK_FDROID,
				'store' => self::LINK_NEXTCLOUD_STORE,
			],
		]);

		$csp = new ContentSecurityPolicy();
		$scheme = parse_url($tiles, PHP_URL_SCHEME);
		$tileHost = parse_url($tiles, PHP_URL_HOST);
		if (!$proxy && is_string($scheme) && is_string($tileHost)) {
			$csp->addAllowedImageDomain($scheme . '://' . str_replace(['{s}.', '{s}'], ['*.', '*'], $tileHost));
		}
		$csp->addAllowedImageDomain('data:');
		$csp->addAllowedImageDomain('blob:');
		$response->setContentSecurityPolicy($csp);
		return $response;
	}

	/**
	 * The companion app (no login: the phone downloads it before it is set up). Served from apk/findmydroid.apk
	 * when one is bundled with this app, otherwise a redirect to apk_url (default: the latest GitHub release).
	 */
	#[PublicPage]
	#[NoCSRFRequired]
	public function apk(): Response {
		$path = $this->appManager->getAppPath(Application::APP_ID) . '/apk/findmydroid.apk';
		if (!is_file($path)) {
			return new RedirectResponse($this->appConfig->getValueString(Application::APP_ID, 'apk_url', self::DEFAULT_APK_URL));
		}
		$r = new StreamResponse($path);
		$r->addHeader('Content-Type', 'application/vnd.android.package-archive');
		$r->addHeader('Content-Disposition', 'attachment; filename="findmydroid.apk"');
		$r->addHeader('Content-Length', (string)filesize($path));
		return $r;
	}
}
