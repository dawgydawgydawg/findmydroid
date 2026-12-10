<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Notification;

use OCA\FindMyDroid\AppInfo\Application;
use OCP\IURLGenerator;
use OCP\IUserManager;
use OCP\L10N\IFactory;
use OCP\Notification\INotification;
use OCP\Notification\INotifier;
use OCP\Notification\UnknownNotificationException;

class Notifier implements INotifier {
	public function __construct(
		private IFactory $l10nFactory,
		private IURLGenerator $urlGenerator,
		private IUserManager $userManager,
	) {
	}

	public function getID(): string {
		return Application::APP_ID;
	}

	public function getName(): string {
		return $this->l10nFactory->get(Application::APP_ID)->t('Find My Droid');
	}

	public function prepare(INotification $notification, string $languageCode): INotification {
		if ($notification->getApp() !== Application::APP_ID) {
			throw new UnknownNotificationException();
		}
		$l = $this->l10nFactory->get(Application::APP_ID, $languageCode);
		$p = $notification->getSubjectParameters();
		$actorUid = (string)($p['actor'] ?? '');
		$actorName = $this->userManager->get($actorUid)?->getDisplayName() ?? $actorUid;
		$device = (string)($p['device'] ?? '');

		$texts = [
			'helper_added' => $l->t('{user} gave you access to find their phone {device}'),
			'ring' => $l->t('{user} made your phone {device} ring'),
			'track' => $l->t('{user} is locating your phone {device}'),
			'lost_on' => $l->t('{user} turned on lost mode for your phone {device}'),
			'lost_off' => $l->t('{user} turned off lost mode for your phone {device}'),
			'paired' => $l->t('A phone ({model}) was just paired as {device}. If that wasn\'t you, make a new pairing code for it.'),
		];
		$subject = $notification->getSubject();
		if (!isset($texts[$subject])) {
			throw new UnknownNotificationException();
		}
		$rich = $texts[$subject];
		$model = (string)($p['model'] ?? '') ?: $l->t('unknown model');
		$params = ['device' => ['type' => 'highlight', 'id' => (string)($p['deviceId'] ?? '0'), 'name' => $device]];
		if (str_contains($rich, '{user}')) {
			$params['user'] = ['type' => 'user', 'id' => $actorUid, 'name' => $actorName];
		}
		if (str_contains($rich, '{model}')) {
			$params['model'] = ['type' => 'highlight', 'id' => 'model', 'name' => $model];
		}
		$notification->setRichSubject($rich, $params);
		$notification->setParsedSubject(str_replace(['{user}', '{device}', '{model}'], [$actorName, '"' . $device . '"', $model], $rich));
		$notification->setLink($this->urlGenerator->linkToRouteAbsolute('findmydroid.page.index') . '#device-' . (int)($p['deviceId'] ?? 0));
		$notification->setIcon($this->urlGenerator->getAbsoluteURL($this->urlGenerator->imagePath(Application::APP_ID, 'app-dark.svg')));
		return $notification;
	}
}
