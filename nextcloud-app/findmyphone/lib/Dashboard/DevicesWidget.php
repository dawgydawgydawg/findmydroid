<?php

declare(strict_types=1);

namespace OCA\FindMyPhone\Dashboard;

use OCA\FindMyPhone\AppInfo\Application;
use OCA\FindMyPhone\Service\DeviceService;
use OCP\AppFramework\Utility\ITimeFactory;
use OCP\Dashboard\IAPIWidgetV2;
use OCP\Dashboard\IButtonWidget;
use OCP\Dashboard\IIconWidget;
use OCP\Dashboard\IReloadableWidget;
use OCP\Dashboard\Model\WidgetButton;
use OCP\Dashboard\Model\WidgetItem;
use OCP\Dashboard\Model\WidgetItems;
use OCP\IDateTimeFormatter;
use OCP\IL10N;
use OCP\IURLGenerator;

class DevicesWidget implements IAPIWidgetV2, IIconWidget, IButtonWidget, IReloadableWidget {
	public function __construct(
		private IL10N $l,
		private IURLGenerator $urlGenerator,
		private IDateTimeFormatter $dateFormatter,
		private ITimeFactory $time,
		private DeviceService $service,
	) {
	}

	public function getId(): string {
		return Application::APP_ID;
	}

	public function getTitle(): string {
		return $this->l->t('Find My Phone');
	}

	public function getOrder(): int {
		return 20;
	}

	public function getIconClass(): string {
		return 'icon-findmyphone';
	}

	public function getIconUrl(): string {
		return $this->urlGenerator->getAbsoluteURL($this->urlGenerator->imagePath(Application::APP_ID, 'app-dark.svg'));
	}

	public function getUrl(): ?string {
		return $this->urlGenerator->linkToRouteAbsolute('findmyphone.page.index');
	}

	public function load(): void {
	}

	public function getReloadInterval(): int {
		return 30;
	}

	public function getWidgetButtons(string $userId): array {
		return [new WidgetButton(WidgetButton::TYPE_MORE, $this->urlGenerator->linkToRouteAbsolute('findmyphone.page.index'), $this->l->t('Open Find My Phone'))];
	}

	public function getItemsV2(string $userId, ?string $since = null, int $limit = 7): WidgetItems {
		$base = $this->urlGenerator->linkToRouteAbsolute('findmyphone.page.index');
		$icon = $this->getIconUrl();
		$items = [];
		foreach (array_slice($this->service->listForUser($userId), 0, $limit) as $d) {
			$parts = [];
			if ($d['ringing']) {
				$parts[] = $this->l->t('RINGING');
			}
			if ($d['lostMode']) {
				$parts[] = $this->l->t('Lost mode on');
			}
			if (!$d['paired']) {
				$parts[] = $this->l->t('Not paired yet');
			} elseif ($d['online']) {
				$parts[] = $this->l->t('Online');
			} elseif ($d['lastContact'] !== null) {
				$parts[] = $this->l->t('Seen %s', [$this->dateFormatter->formatTimeSpan($d['lastContact'])]);
			}
			if ($d['battery'] !== null) {
				$parts[] = $this->l->t('Battery %s%%', [$d['battery']]);
			}
			$title = $d['role'] === DeviceService::ROLE_OWNER ? $d['name'] : $this->l->t('%1$s (%2$s)', [$d['name'], $d['ownerName']]);
			$items[] = new WidgetItem($title, implode(' · ', $parts), $base . '#device-' . $d['id'], $icon, (string)$d['id']);
		}
		return new WidgetItems($items, $this->l->t('No phones yet. Open Find My Phone to add yours.'));
	}
}
