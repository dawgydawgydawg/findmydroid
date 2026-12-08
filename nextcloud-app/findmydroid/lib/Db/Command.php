<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Db;

use OCP\AppFramework\Db\Entity;

/**
 * @method int getDeviceId()
 * @method void setDeviceId(int $v)
 * @method string getType()
 * @method void setType(string $v)
 * @method ?string getPayload()
 * @method void setPayload(?string $v)
 * @method string getIssuedBy()
 * @method void setIssuedBy(string $v)
 * @method string getStatus()
 * @method void setStatus(string $v)
 * @method ?string getResult()
 * @method void setResult(?string $v)
 * @method int getCreatedAt()
 * @method void setCreatedAt(int $v)
 * @method ?int getDeliveredAt()
 * @method void setDeliveredAt(?int $v)
 * @method ?int getDoneAt()
 * @method void setDoneAt(?int $v)
 */
class Command extends Entity {
	public const STATUS_PENDING = 'pending';
	public const STATUS_DELIVERED = 'delivered';
	public const STATUS_DONE = 'done';
	public const STATUS_FAILED = 'failed';
	public const STATUS_EXPIRED = 'expired';

	protected $deviceId = 0;
	protected $type = '';
	protected $payload;
	protected $issuedBy = '';
	protected $status = self::STATUS_PENDING;
	protected $result;
	protected $createdAt = 0;
	protected $deliveredAt;
	protected $doneAt;

	public function __construct() {
		$this->addType('id', 'integer');
		$this->addType('deviceId', 'integer');
		$this->addType('createdAt', 'integer');
		$this->addType('deliveredAt', 'integer');
		$this->addType('doneAt', 'integer');
	}

	public function payloadArray(): array {
		$p = $this->payload ? json_decode($this->payload, true) : null;
		return is_array($p) ? $p : [];
	}
}
