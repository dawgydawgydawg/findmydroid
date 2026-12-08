<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Listener;

use OCA\FindMyDroid\Service\DeviceService;
use OCP\EventDispatcher\Event;
use OCP\EventDispatcher\IEventListener;
use OCP\User\Events\UserDeletedEvent;

/** @template-implements IEventListener<UserDeletedEvent> */
class UserDeletedListener implements IEventListener {
	public function __construct(
		private DeviceService $service,
	) {
	}

	public function handle(Event $event): void {
		if ($event instanceof UserDeletedEvent) {
			$this->service->deleteAllOfUser($event->getUser()->getUID());
		}
	}
}
