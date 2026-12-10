<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Db;

use OCP\AppFramework\Db\QBMapper;
use OCP\DB\QueryBuilder\IQueryBuilder;
use OCP\IDBConnection;

/** @extends QBMapper<Location> */
class LocationMapper extends QBMapper {
	public function __construct(IDBConnection $db) {
		parent::__construct($db, 'fmp_locations', Location::class);
	}

	/** @return Location[] oldest first */
	public function findSince(int $deviceId, int $since, int $limit = 2000): array {
		$qb = $this->db->getQueryBuilder();
		$qb->select('*')->from($this->getTableName())
			->where($qb->expr()->eq('device_id', $qb->createNamedParameter($deviceId, IQueryBuilder::PARAM_INT)))
			->andWhere($qb->expr()->gte('fix_at', $qb->createNamedParameter($since, IQueryBuilder::PARAM_INT)))
			->orderBy('fix_at', 'DESC')
			->setMaxResults($limit);
		return array_reverse($this->findEntities($qb));
	}

	public function deleteByDevice(int $deviceId): void {
		$qb = $this->db->getQueryBuilder();
		$qb->delete($this->getTableName())
			->where($qb->expr()->eq('device_id', $qb->createNamedParameter($deviceId, IQueryBuilder::PARAM_INT)));
		$qb->executeStatement();
	}

	public function countReceivedSince(int $deviceId, int $since): int {
		$qb = $this->db->getQueryBuilder();
		$qb->select($qb->func()->count('*', 'n'))->from($this->getTableName())
			->where($qb->expr()->eq('device_id', $qb->createNamedParameter($deviceId, IQueryBuilder::PARAM_INT)))
			->andWhere($qb->expr()->gte('received_at', $qb->createNamedParameter($since, IQueryBuilder::PARAM_INT)));
		$res = $qb->executeQuery();
		$n = (int)$res->fetchOne();
		$res->closeCursor();
		return $n;
	}

	public function deleteOlderThan(int $time): int {
		$qb = $this->db->getQueryBuilder();
		$qb->delete($this->getTableName())
			->where($qb->expr()->lt('received_at', $qb->createNamedParameter($time, IQueryBuilder::PARAM_INT)));
		return $qb->executeStatement();
	}
}
