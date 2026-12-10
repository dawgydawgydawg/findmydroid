<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Db;

use OCP\AppFramework\Db\Entity;

/**
 * @method string getOwnerUid()
 * @method void setOwnerUid(string $v)
 * @method string getName()
 * @method void setName(string $v)
 * @method ?string getTokenHash()
 * @method void setTokenHash(?string $v)
 * @method ?string getNextTokenHash()
 * @method void setNextTokenHash(?string $v)
 * @method ?int getTokenIssuedAt()
 * @method void setTokenIssuedAt(?int $v)
 * @method int getCreatedAt()
 * @method void setCreatedAt(int $v)
 * @method ?int getPairedAt()
 * @method void setPairedAt(?int $v)
 * @method ?int getLastContact()
 * @method void setLastContact(?int $v)
 * @method ?string getModel()
 * @method void setModel(?string $v)
 * @method ?string getAppVersion()
 * @method void setAppVersion(?string $v)
 * @method ?int getBattery()
 * @method void setBattery(?int $v)
 * @method ?int getCharging()
 * @method void setCharging(?int $v)
 * @method int getRinging()
 * @method void setRinging(int $v)
 * @method int getLostMode()
 * @method void setLostMode(int $v)
 * @method ?string getLostMessage()
 * @method void setLostMessage(?string $v)
 * @method int getInstant()
 * @method void setInstant(int $v)
 * @method ?int getTrackingUntil()
 * @method void setTrackingUntil(?int $v)
 * @method ?float getLastLat()
 * @method void setLastLat(?float $v)
 * @method ?float getLastLon()
 * @method void setLastLon(?float $v)
 * @method ?float getLastAcc()
 * @method void setLastAcc(?float $v)
 * @method ?int getLastFixAt()
 * @method void setLastFixAt(?int $v)
 * @method ?string getLastProvider()
 * @method void setLastProvider(?string $v)
 */
class Device extends Entity {
	protected $ownerUid = '';
	protected $name = '';
	protected $tokenHash;
	protected $nextTokenHash;
	protected $tokenIssuedAt;
	protected $createdAt = 0;
	protected $pairedAt;
	protected $lastContact;
	protected $model;
	protected $appVersion;
	protected $battery;
	protected $charging;
	protected $ringing = 0;
	protected $lostMode = 0;
	protected $lostMessage;
	protected $instant = 0;
	protected $trackingUntil;
	protected $lastLat;
	protected $lastLon;
	protected $lastAcc;
	protected $lastFixAt;
	protected $lastProvider;

	public function __construct() {
		$this->addType('id', 'integer');
		$this->addType('createdAt', 'integer');
		$this->addType('pairedAt', 'integer');
		$this->addType('tokenIssuedAt', 'integer');
		$this->addType('lastContact', 'integer');
		$this->addType('battery', 'integer');
		$this->addType('charging', 'integer');
		$this->addType('ringing', 'integer');
		$this->addType('lostMode', 'integer');
		$this->addType('instant', 'integer');
		$this->addType('trackingUntil', 'integer');
		$this->addType('lastLat', 'float');
		$this->addType('lastLon', 'float');
		$this->addType('lastAcc', 'float');
		$this->addType('lastFixAt', 'integer');
	}
}
