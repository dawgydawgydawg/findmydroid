<?php

declare(strict_types=1);

namespace OCA\FindMyDroid\Migration;

use Closure;
use OCP\DB\ISchemaWrapper;
use OCP\DB\Types;
use OCP\Migration\IOutput;
use OCP\Migration\SimpleMigrationStep;

/** 1.3.0: pairing codes expire, and phones can swap their token for a fresh one */
class Version1300Date20261210000000 extends SimpleMigrationStep {
	public function changeSchema(IOutput $output, Closure $schemaClosure, array $options): ?ISchemaWrapper {
		/** @var ISchemaWrapper $schema */
		$schema = $schemaClosure();
		$t = $schema->getTable('fmp_devices');
		$changed = false;
		if (!$t->hasColumn('token_issued_at')) {
			// when the current token was made; an unused pairing code expires after DeviceService::PAIRING_TTL
			$t->addColumn('token_issued_at', Types::BIGINT, ['notnull' => false]);
			$changed = true;
		}
		if (!$t->hasColumn('next_token_hash')) {
			// a fresh token handed to the phone; it replaces token_hash the first time the phone uses it
			$t->addColumn('next_token_hash', Types::STRING, ['notnull' => false, 'length' => 64]);
			$changed = true;
		}
		return $changed ? $schema : null;
	}
}
