<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Db;

use OCP\AppFramework\Db\QBMapper;
use OCP\DB\QueryBuilder\IQueryBuilder;
use OCP\IDBConnection;

/** @extends QBMapper<Command> */
class CommandMapper extends QBMapper {
	public function __construct(IDBConnection $db) {
		parent::__construct($db, 'fmp_commands', Command::class);
	}

	/** @return Command[] */
	public function findPending(int $deviceId): array {
		$qb = $this->db->getQueryBuilder();
		$qb->select('*')->from($this->getTableName())
			->where($qb->expr()->eq('device_id', $qb->createNamedParameter($deviceId, IQueryBuilder::PARAM_INT)))
			->andWhere($qb->expr()->eq('status', $qb->createNamedParameter(Command::STATUS_PENDING)))
			->orderBy('id', 'ASC');
		return $this->findEntities($qb);
	}

	/**
	 * Commands the phone was given before $deliveredBefore and has not answered, created after $createdAfter.
	 *
	 * @return Command[] oldest first
	 */
	public function findUnanswered(int $deviceId, int $deliveredBefore, int $createdAfter): array {
		$qb = $this->db->getQueryBuilder();
		$qb->select('*')->from($this->getTableName())
			->where($qb->expr()->eq('device_id', $qb->createNamedParameter($deviceId, IQueryBuilder::PARAM_INT)))
			->andWhere($qb->expr()->eq('status', $qb->createNamedParameter(Command::STATUS_DELIVERED)))
			->andWhere($qb->expr()->lt('delivered_at', $qb->createNamedParameter($deliveredBefore, IQueryBuilder::PARAM_INT)))
			->andWhere($qb->expr()->gte('created_at', $qb->createNamedParameter($createdAfter, IQueryBuilder::PARAM_INT)))
			->orderBy('id', 'ASC');
		return $this->findEntities($qb);
	}

	/** @return Command[] newest first */
	public function findRecent(int $deviceId, int $limit = 15): array {
		$qb = $this->db->getQueryBuilder();
		$qb->select('*')->from($this->getTableName())
			->where($qb->expr()->eq('device_id', $qb->createNamedParameter($deviceId, IQueryBuilder::PARAM_INT)))
			->orderBy('id', 'DESC')
			->setMaxResults($limit);
		return $this->findEntities($qb);
	}

	public function findForDevice(int $id, int $deviceId): ?Command {
		$qb = $this->db->getQueryBuilder();
		$qb->select('*')->from($this->getTableName())
			->where($qb->expr()->eq('id', $qb->createNamedParameter($id, IQueryBuilder::PARAM_INT)))
			->andWhere($qb->expr()->eq('device_id', $qb->createNamedParameter($deviceId, IQueryBuilder::PARAM_INT)));
		$r = $this->findEntities($qb);
		return $r[0] ?? null;
	}

	public function deleteByDevice(int $deviceId): void {
		$qb = $this->db->getQueryBuilder();
		$qb->delete($this->getTableName())
			->where($qb->expr()->eq('device_id', $qb->createNamedParameter($deviceId, IQueryBuilder::PARAM_INT)));
		$qb->executeStatement();
	}

	/** pending commands nobody picked up in time are not run any more (a ring a day later is no use) */
	public function expirePendingBefore(int $time): int {
		$qb = $this->db->getQueryBuilder();
		$qb->update($this->getTableName())
			->set('status', $qb->createNamedParameter(Command::STATUS_EXPIRED))
			->where($qb->expr()->eq('status', $qb->createNamedParameter(Command::STATUS_PENDING)))
			->andWhere($qb->expr()->lt('created_at', $qb->createNamedParameter($time, IQueryBuilder::PARAM_INT)));
		return $qb->executeStatement();
	}

	public function deleteOlderThan(int $time): int {
		$qb = $this->db->getQueryBuilder();
		$qb->delete($this->getTableName())
			->where($qb->expr()->lt('created_at', $qb->createNamedParameter($time, IQueryBuilder::PARAM_INT)));
		return $qb->executeStatement();
	}
}
