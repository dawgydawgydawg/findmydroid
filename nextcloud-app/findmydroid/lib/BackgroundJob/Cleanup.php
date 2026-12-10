<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\BackgroundJob;

use OCA\FindMyDroid\AppInfo\Application;
use OCA\FindMyDroid\Controller\TileController;
use OCA\FindMyDroid\Db\CommandMapper;
use OCA\FindMyDroid\Db\LocationMapper;
use OCA\FindMyDroid\Service\DeviceService;
use OCP\AppFramework\Utility\ITimeFactory;
use OCP\BackgroundJob\IJob;
use OCP\BackgroundJob\TimedJob;
use OCP\Files\IAppData;
use OCP\Files\NotFoundException;
use OCP\IAppConfig;

/** hourly: drops location history past its keep time (default 7 days) and stale commands; and keeps the map tile cache under its cap */
class Cleanup extends TimedJob {
	public function __construct(
		ITimeFactory $time,
		private LocationMapper $locations,
		private CommandMapper $commands,
		private IAppConfig $appConfig,
		private IAppData $appData,
	) {
		parent::__construct($time);
		$this->setInterval(3600);
		$this->setTimeSensitivity(IJob::TIME_INSENSITIVE);
	}

	protected function run($argument): void {
		$now = $this->time->getTime();
		$days = max(0, min(DeviceService::MAX_HISTORY_DAYS, $this->appConfig->getValueInt(Application::APP_ID, 'history_days', DeviceService::DEFAULT_HISTORY_DAYS)));
		// history_days = 0: keep no history at all (only the phone's last known position, stored with the phone)
		$this->locations->deleteOlderThan($days === 0 ? $now + 1 : $now - $days * 86400);
		$this->commands->expirePendingBefore($now - DeviceService::COMMAND_TTL);
		$this->commands->deleteOlderThan($now - 30 * 86400);

		$this->pruneTiles($now);
	}

	/** deletes tiles unused for KEEP, then the oldest above MAX_CACHED (down to 90% of it) */
	private function pruneTiles(int $now): void {
		try {
			$files = $this->appData->getFolder(TileController::FOLDER)->getDirectoryListing();
		} catch (NotFoundException) {
			return;
		}
		$kept = [];
		foreach ($files as $file) {
			if ($file->getMTime() < $now - TileController::KEEP) {
				$file->delete();
			} else {
				$kept[] = $file;
			}
		}
		if (count($kept) > TileController::MAX_CACHED) {
			usort($kept, static fn ($a, $b) => $a->getMTime() <=> $b->getMTime());
			foreach (array_slice($kept, 0, count($kept) - intdiv(TileController::MAX_CACHED * 9, 10)) as $file) {
				$file->delete();
			}
		}
	}
}
