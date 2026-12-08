<?php

declare(strict_types=1);

namespace OCA\FindMyPhone\Db;

use OCP\AppFramework\Db\QBMapper;
use OCP\DB\QueryBuilder\IQueryBuilder;
use OCP\IDBConnection;

/** @extends QBMapper<Helper> */
class HelperMapper extends QBMapper {
	public function __construct(IDBConnection $db) {
		parent::__construct($db, 'fmp_helpers', Helper::class);
	}

	/** @return Helper[] */
	public function findByDevice(int $deviceId): array {
		$qb = $this->db->getQueryBuilder();
		$qb->select('*')->from($this->getTableName())
			->where($qb->expr()->eq('device_id', $qb->createNamedParameter($deviceId, IQueryBuilder::PARAM_INT)))
			->orderBy('helper_uid', 'ASC');
		return $this->findEntities($qb);
	}

	public function isHelper(int $deviceId, string $uid): bool {
		$qb = $this->db->getQueryBuilder();
		$qb->select('id')->from($this->getTableName())
			->where($qb->expr()->eq('device_id', $qb->createNamedParameter($deviceId, IQueryBuilder::PARAM_INT)))
			->andWhere($qb->expr()->eq('helper_uid', $qb->createNamedParameter($uid)))
			->setMaxResults(1);
		$res = $qb->executeQuery();
		$row = $res->fetch();
		$res->closeCursor();
		return $row !== false;
	}

	public function deleteOne(int $deviceId, string $uid): void {
		$qb = $this->db->getQueryBuilder();
		$qb->delete($this->getTableName())
			->where($qb->expr()->eq('device_id', $qb->createNamedParameter($deviceId, IQueryBuilder::PARAM_INT)))
			->andWhere($qb->expr()->eq('helper_uid', $qb->createNamedParameter($uid)));
		$qb->executeStatement();
	}

	public function deleteByDevice(int $deviceId): void {
		$qb = $this->db->getQueryBuilder();
		$qb->delete($this->getTableName())
			->where($qb->expr()->eq('device_id', $qb->createNamedParameter($deviceId, IQueryBuilder::PARAM_INT)));
		$qb->executeStatement();
	}

	public function deleteByHelper(string $uid): void {
		$qb = $this->db->getQueryBuilder();
		$qb->delete($this->getTableName())
			->where($qb->expr()->eq('helper_uid', $qb->createNamedParameter($uid)));
		$qb->executeStatement();
	}
}
