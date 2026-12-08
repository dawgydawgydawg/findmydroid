<?php

declare(strict_types=1);

namespace OCA\FindMyPhone\Migration;

use Closure;
use OCP\DB\ISchemaWrapper;
use OCP\DB\Types;
use OCP\Migration\IOutput;
use OCP\Migration\SimpleMigrationStep;

class Version1000Date20261208000000 extends SimpleMigrationStep {
	public function changeSchema(IOutput $output, Closure $schemaClosure, array $options): ?ISchemaWrapper {
		/** @var ISchemaWrapper $schema */
		$schema = $schemaClosure();

		if (!$schema->hasTable('fmp_devices')) {
			$t = $schema->createTable('fmp_devices');
			$t->addColumn('id', Types::BIGINT, ['autoincrement' => true, 'notnull' => true, 'unsigned' => true]);
			$t->addColumn('owner_uid', Types::STRING, ['notnull' => true, 'length' => 64]);
			$t->addColumn('name', Types::STRING, ['notnull' => true, 'length' => 128]);
			$t->addColumn('token_hash', Types::STRING, ['notnull' => false, 'length' => 64]);
			$t->addColumn('created_at', Types::BIGINT, ['notnull' => true, 'default' => 0]);
			$t->addColumn('paired_at', Types::BIGINT, ['notnull' => false]);
			$t->addColumn('last_contact', Types::BIGINT, ['notnull' => false]);
			$t->addColumn('model', Types::STRING, ['notnull' => false, 'length' => 128]);
			$t->addColumn('app_version', Types::STRING, ['notnull' => false, 'length' => 32]);
			$t->addColumn('battery', Types::SMALLINT, ['notnull' => false]);
			$t->addColumn('charging', Types::SMALLINT, ['notnull' => false]);
			$t->addColumn('ringing', Types::SMALLINT, ['notnull' => true, 'default' => 0]);
			$t->addColumn('lost_mode', Types::SMALLINT, ['notnull' => true, 'default' => 0]);
			$t->addColumn('lost_message', Types::STRING, ['notnull' => false, 'length' => 500]);
			$t->addColumn('instant', Types::SMALLINT, ['notnull' => true, 'default' => 0]);
			$t->addColumn('tracking_until', Types::BIGINT, ['notnull' => false]);
			$t->addColumn('last_lat', Types::FLOAT, ['notnull' => false]);
			$t->addColumn('last_lon', Types::FLOAT, ['notnull' => false]);
			$t->addColumn('last_acc', Types::FLOAT, ['notnull' => false]);
			$t->addColumn('last_fix_at', Types::BIGINT, ['notnull' => false]);
			$t->addColumn('last_provider', Types::STRING, ['notnull' => false, 'length' => 16]);
			$t->setPrimaryKey(['id']);
			$t->addIndex(['owner_uid'], 'fmp_dev_owner');
		}

		if (!$schema->hasTable('fmp_locations')) {
			$t = $schema->createTable('fmp_locations');
			$t->addColumn('id', Types::BIGINT, ['autoincrement' => true, 'notnull' => true, 'unsigned' => true]);
			$t->addColumn('device_id', Types::BIGINT, ['notnull' => true, 'unsigned' => true]);
			$t->addColumn('lat', Types::FLOAT, ['notnull' => true]);
			$t->addColumn('lon', Types::FLOAT, ['notnull' => true]);
			$t->addColumn('acc', Types::FLOAT, ['notnull' => false]);
			$t->addColumn('alt', Types::FLOAT, ['notnull' => false]);
			$t->addColumn('speed', Types::FLOAT, ['notnull' => false]);
			$t->addColumn('bearing', Types::FLOAT, ['notnull' => false]);
			$t->addColumn('provider', Types::STRING, ['notnull' => false, 'length' => 16]);
			$t->addColumn('battery', Types::SMALLINT, ['notnull' => false]);
			$t->addColumn('fix_at', Types::BIGINT, ['notnull' => true]);
			$t->addColumn('received_at', Types::BIGINT, ['notnull' => true]);
			$t->setPrimaryKey(['id']);
			$t->addIndex(['device_id', 'fix_at'], 'fmp_loc_dev_time');
		}

		if (!$schema->hasTable('fmp_commands')) {
			$t = $schema->createTable('fmp_commands');
			$t->addColumn('id', Types::BIGINT, ['autoincrement' => true, 'notnull' => true, 'unsigned' => true]);
			$t->addColumn('device_id', Types::BIGINT, ['notnull' => true, 'unsigned' => true]);
			$t->addColumn('type', Types::STRING, ['notnull' => true, 'length' => 16]);
			$t->addColumn('payload', Types::TEXT, ['notnull' => false]);
			$t->addColumn('issued_by', Types::STRING, ['notnull' => true, 'length' => 64]);
			$t->addColumn('status', Types::STRING, ['notnull' => true, 'length' => 16, 'default' => 'pending']);
			$t->addColumn('result', Types::STRING, ['notnull' => false, 'length' => 255]);
			$t->addColumn('created_at', Types::BIGINT, ['notnull' => true]);
			$t->addColumn('delivered_at', Types::BIGINT, ['notnull' => false]);
			$t->addColumn('done_at', Types::BIGINT, ['notnull' => false]);
			$t->setPrimaryKey(['id']);
			$t->addIndex(['device_id', 'status'], 'fmp_cmd_dev_status');
		}

		if (!$schema->hasTable('fmp_helpers')) {
			$t = $schema->createTable('fmp_helpers');
			$t->addColumn('id', Types::BIGINT, ['autoincrement' => true, 'notnull' => true, 'unsigned' => true]);
			$t->addColumn('device_id', Types::BIGINT, ['notnull' => true, 'unsigned' => true]);
			$t->addColumn('helper_uid', Types::STRING, ['notnull' => true, 'length' => 64]);
			$t->addColumn('created_at', Types::BIGINT, ['notnull' => true]);
			$t->setPrimaryKey(['id']);
			$t->addUniqueIndex(['device_id', 'helper_uid'], 'fmp_help_dev_uid');
			$t->addIndex(['helper_uid'], 'fmp_help_uid');
		}

		return $schema;
	}
}
