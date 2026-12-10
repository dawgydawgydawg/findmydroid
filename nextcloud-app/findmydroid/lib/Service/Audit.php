<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Service;

use OCA\FindMyDroid\Db\Device;
use OCP\EventDispatcher\IEventDispatcher;
use OCP\Log\Audit\CriticalActionPerformedEvent;

/**
 * Writes security-relevant actions to Nextcloud's audit log (shown when the admin_audit app is enabled).
 * Messages use %s placeholders filled from the parameters in order.
 */
class Audit {
	public function __construct(
		private IEventDispatcher $dispatcher,
	) {
	}

	/** $actor is a user id, or "phone" for things the phone itself did */
	public function log(string $actor, string $action, Device $d, array $extra = []): void {
		$params = ['actor' => $actor, 'action' => $action, 'device' => $d->getName(), 'deviceId' => (string)$d->getId(), 'owner' => $d->getOwnerUid()];
		$message = 'Find My Droid: %s %s for phone "%s" (id %s) owned by %s';
		foreach ($extra as $k => $v) {
			$params[$k] = (string)$v;
			$message .= ', ' . $k . ' %s';
		}
		$this->dispatcher->dispatchTyped(new CriticalActionPerformedEvent($message, $params));
	}
}
