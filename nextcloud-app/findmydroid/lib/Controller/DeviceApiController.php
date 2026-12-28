<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Controller;

use OCA\FindMyDroid\AppInfo\Application;
use OCA\FindMyDroid\Db\Device;
use OCA\FindMyDroid\Service\DeviceService;
use OCP\AppFramework\Controller;
use OCP\AppFramework\Http;
use OCP\AppFramework\Http\Attribute\AnonRateLimit;
use OCP\AppFramework\Http\Attribute\BruteForceProtection;
use OCP\AppFramework\Http\Attribute\NoCSRFRequired;
use OCP\AppFramework\Http\Attribute\PublicPage;
use OCP\AppFramework\Http\JSONResponse;
use OCP\IRequest;
use OCP\ISession;

/**
 * The phone's API. A phone proves who it is with the X-FindMyDroid-Token header
 * ("<deviceId>.<secret>", handed over once at pairing). It has no Nextcloud login.
 */
class DeviceApiController extends Controller {
	public function __construct(
		IRequest $request,
		private DeviceService $service,
		private ISession $session,
	) {
		parent::__construct(Application::APP_ID, $request);
	}

	private function device(): ?Device {
		// a phone never needs the PHP session; release it so a long-poll blocks nothing
		$this->session->close();
		return $this->service->authenticateDevice($this->request->getHeader('X-FindMyDroid-Token'));
	}

	private function denied(): JSONResponse {
		$r = new JSONResponse(['error' => 'Unknown or replaced phone token. Pair the phone again.'], Http::STATUS_UNAUTHORIZED);
		$r->throttle();
		return $r;
	}

	/** the JSON body; at most 1 MB is read (500 fixes are about 100 KB) */
	private function body(): array {
		$raw = file_get_contents('php://input', false, null, 0, 1024 * 1024 + 1);
		if ($raw !== false && strlen($raw) > 1024 * 1024) {
			return [];
		}
		$data = $raw ? json_decode($raw, true) : null;
		return is_array($data) ? $data : [];
	}

	#[PublicPage]
	#[NoCSRFRequired]
	#[BruteForceProtection(action: 'findmydroid_device')]
	#[AnonRateLimit(limit: 60, period: 60)]
	public function hello(): JSONResponse {
		$d = $this->device();
		if ($d === null) {
			return $this->denied();
		}
		// app 1.3.0+ asks for a fresh token on every hello; older apps keep using their pairing token
		$rotate = $this->request->getHeader('X-FindMyDroid-Rotate') === '1';
		return new JSONResponse($this->service->hello($d, $this->body(), $rotate));
	}

	#[PublicPage]
	#[NoCSRFRequired]
	#[BruteForceProtection(action: 'findmydroid_device')]
	#[AnonRateLimit(limit: 300, period: 60)]
	public function report(): JSONResponse {
		$d = $this->device();
		return $d === null ? $this->denied() : new JSONResponse($this->service->report($d, $this->body()));
	}

	#[PublicPage]
	#[NoCSRFRequired]
	#[BruteForceProtection(action: 'findmydroid_device')]
	#[AnonRateLimit(limit: 300, period: 60)]
	public function poll(int $wait = 25, int $instant = 0): JSONResponse {
		$d = $this->device();
		if ($d === null) {
			return $this->denied();
		}
		$wait = max(0, min(DeviceService::MAX_POLL_WAIT, $wait));
		// waiting is sleep, which PHP normally doesn't count; where it does, leave room for the whole wait
		set_time_limit($wait + 60);
		return new JSONResponse($this->service->poll($d, $wait, $instant === 1));
	}
}
