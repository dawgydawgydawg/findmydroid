<?php

declare(strict_types=1);

namespace OCA\FindMyPhone\Controller;

use OCA\FindMyPhone\AppInfo\Application;
use OCA\FindMyPhone\Db\Device;
use OCA\FindMyPhone\Service\DeviceService;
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
 * The phone's API. A phone proves who it is with the X-FindMyPhone-Token header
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
		return $this->service->authenticateDevice((string)$this->request->getHeader('X-FindMyPhone-Token'));
	}

	private function denied(): JSONResponse {
		$r = new JSONResponse(['error' => 'Unknown or replaced phone token. Pair the phone again.'], Http::STATUS_UNAUTHORIZED);
		$r->throttle();
		return $r;
	}

	private function body(): array {
		$raw = file_get_contents('php://input');
		$data = $raw ? json_decode($raw, true) : null;
		return is_array($data) ? $data : [];
	}

	#[PublicPage]
	#[NoCSRFRequired]
	#[BruteForceProtection(action: 'findmyphone_device')]
	#[AnonRateLimit(limit: 60, period: 60)]
	public function hello(): JSONResponse {
		$d = $this->device();
		return $d === null ? $this->denied() : new JSONResponse($this->service->hello($d, $this->body()));
	}

	#[PublicPage]
	#[NoCSRFRequired]
	#[BruteForceProtection(action: 'findmyphone_device')]
	#[AnonRateLimit(limit: 300, period: 60)]
	public function report(): JSONResponse {
		$d = $this->device();
		return $d === null ? $this->denied() : new JSONResponse($this->service->report($d, $this->body()));
	}

	#[PublicPage]
	#[NoCSRFRequired]
	#[BruteForceProtection(action: 'findmyphone_device')]
	#[AnonRateLimit(limit: 300, period: 60)]
	public function poll(int $wait = 25, int $instant = 0): JSONResponse {
		$d = $this->device();
		if ($d === null) {
			return $this->denied();
		}
		set_time_limit(90);
		return new JSONResponse($this->service->poll($d, $wait, $instant === 1));
	}
}
