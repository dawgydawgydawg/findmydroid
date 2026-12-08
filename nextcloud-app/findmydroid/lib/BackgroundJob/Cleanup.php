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

/** hourly: drops location history past its keep time (default 7 days) and stale commands; daily: old cached map tiles */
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
		$days = max(1, $this->appConfig->getValueInt(Application::APP_ID, 'history_days', 7));
		$this->locations->deleteOlderThan($now - $days * 86400);
		$this->commands->expirePendingBefore($now - DeviceService::COMMAND_TTL);
		$this->commands->deleteOlderThan($now - 30 * 86400);

		if ($now - $this->appConfig->getValueInt(Application::APP_ID, 'tiles_pruned_at', 0) > 86400) {
			$this->appConfig->setValueInt(Application::APP_ID, 'tiles_pruned_at', $now);
			try {
				foreach ($this->appData->getFolder(TileController::FOLDER)->getDirectoryListing() as $file) {
					if ($file->getMTime() < $now - TileController::KEEP) {
						$file->delete();
					}
				}
			} catch (NotFoundException) {
			}
		}
	}
}
