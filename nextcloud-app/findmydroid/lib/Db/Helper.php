<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Db;

use OCP\AppFramework\Db\Entity;

/**
 * @method int getDeviceId()
 * @method void setDeviceId(int $v)
 * @method string getHelperUid()
 * @method void setHelperUid(string $v)
 * @method int getCreatedAt()
 * @method void setCreatedAt(int $v)
 */
class Helper extends Entity {
	protected $deviceId = 0;
	protected $helperUid = '';
	protected $createdAt = 0;

	public function __construct() {
		$this->addType('id', 'integer');
		$this->addType('deviceId', 'integer');
		$this->addType('createdAt', 'integer');
	}
}
