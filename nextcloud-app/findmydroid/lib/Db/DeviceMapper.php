<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Db;

use OCP\AppFramework\Db\DoesNotExistException;
use OCP\AppFramework\Db\QBMapper;
use OCP\DB\QueryBuilder\IQueryBuilder;
use OCP\IDBConnection;

/** @extends QBMapper<Device> */
class DeviceMapper extends QBMapper {
	public function __construct(IDBConnection $db) {
		parent::__construct($db, 'fmp_devices', Device::class);
	}

	/** @throws DoesNotExistException */
	public function findById(int $id): Device {
		$qb = $this->db->getQueryBuilder();
		$qb->select('*')->from($this->getTableName())
			->where($qb->expr()->eq('id', $qb->createNamedParameter($id, IQueryBuilder::PARAM_INT)));
		return $this->findEntity($qb);
	}

	/** notes that the phone is still in contact, without touching anything else a parallel request may be changing */
	public function touch(int $id, int $time): void {
		$qb = $this->db->getQueryBuilder();
		$qb->update($this->getTableName())
			->set('last_contact', $qb->createNamedParameter($time, IQueryBuilder::PARAM_INT))
			->where($qb->expr()->eq('id', $qb->createNamedParameter($id, IQueryBuilder::PARAM_INT)));
		$qb->executeStatement();
	}

	/** @return Device[] */
	public function findByOwner(string $uid): array {
		$qb = $this->db->getQueryBuilder();
		$qb->select('*')->from($this->getTableName())
			->where($qb->expr()->eq('owner_uid', $qb->createNamedParameter($uid)))
			->orderBy('name', 'ASC');
		return $this->findEntities($qb);
	}

	/** @return Device[] devices where $uid is a helper */
	public function findHelpedBy(string $uid): array {
		$qb = $this->db->getQueryBuilder();
		$qb->select('d.*')->from($this->getTableName(), 'd')
			->innerJoin('d', 'fmp_helpers', 'h', $qb->expr()->eq('h.device_id', 'd.id'))
			->where($qb->expr()->eq('h.helper_uid', $qb->createNamedParameter($uid)))
			->orderBy('d.name', 'ASC');
		return $this->findEntities($qb);
	}
}
