<?php

declare(strict_types=1);

namespace OCA\FindMyPhone\Db;

use OCP\AppFramework\Db\Entity;

/**
 * @method int getDeviceId()
 * @method void setDeviceId(int $v)
 * @method float getLat()
 * @method void setLat(float $v)
 * @method float getLon()
 * @method void setLon(float $v)
 * @method ?float getAcc()
 * @method void setAcc(?float $v)
 * @method ?float getAlt()
 * @method void setAlt(?float $v)
 * @method ?float getSpeed()
 * @method void setSpeed(?float $v)
 * @method ?float getBearing()
 * @method void setBearing(?float $v)
 * @method ?string getProvider()
 * @method void setProvider(?string $v)
 * @method ?int getBattery()
 * @method void setBattery(?int $v)
 * @method int getFixAt()
 * @method void setFixAt(int $v)
 * @method int getReceivedAt()
 * @method void setReceivedAt(int $v)
 */
class Location extends Entity implements \JsonSerializable {
	protected $deviceId = 0;
	protected $lat = 0.0;
	protected $lon = 0.0;
	protected $acc;
	protected $alt;
	protected $speed;
	protected $bearing;
	protected $provider;
	protected $battery;
	protected $fixAt = 0;
	protected $receivedAt = 0;

	public function __construct() {
		$this->addType('id', 'integer');
		$this->addType('deviceId', 'integer');
		$this->addType('lat', 'float');
		$this->addType('lon', 'float');
		$this->addType('acc', 'float');
		$this->addType('alt', 'float');
		$this->addType('speed', 'float');
		$this->addType('bearing', 'float');
		$this->addType('battery', 'integer');
		$this->addType('fixAt', 'integer');
		$this->addType('receivedAt', 'integer');
	}

	public function jsonSerialize(): array {
		return [
			'lat' => $this->lat,
			'lon' => $this->lon,
			'acc' => $this->acc,
			'alt' => $this->alt,
			'speed' => $this->speed,
			'bearing' => $this->bearing,
			'provider' => $this->provider,
			'battery' => $this->battery,
			'time' => $this->fixAt,
		];
	}
}
