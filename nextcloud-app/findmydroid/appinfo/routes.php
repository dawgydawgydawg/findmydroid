<?php

declare(strict_types=1);

return [
	'routes' => [
		['name' => 'page#index', 'url' => '/', 'verb' => 'GET'],
		['name' => 'page#apk', 'url' => '/apk', 'verb' => 'GET'],
		['name' => 'tile#tile', 'url' => '/tiles/{z}/{x}/{y}.png', 'verb' => 'GET'],

		// Web UI (logged-in user, CSRF protected)
		['name' => 'api#listDevices', 'url' => '/api/devices', 'verb' => 'GET'],
		['name' => 'api#createDevice', 'url' => '/api/devices', 'verb' => 'POST'],
		['name' => 'api#renameDevice', 'url' => '/api/devices/{id}', 'verb' => 'PUT'],
		['name' => 'api#deleteDevice', 'url' => '/api/devices/{id}', 'verb' => 'DELETE'],
		['name' => 'api#newPairing', 'url' => '/api/devices/{id}/pair', 'verb' => 'POST'],
		['name' => 'api#history', 'url' => '/api/devices/{id}/history', 'verb' => 'GET'],
		['name' => 'api#commandLog', 'url' => '/api/devices/{id}/commands', 'verb' => 'GET'],
		['name' => 'api#ring', 'url' => '/api/devices/{id}/ring', 'verb' => 'POST'],
		['name' => 'api#stop', 'url' => '/api/devices/{id}/stop', 'verb' => 'POST'],
		['name' => 'api#locate', 'url' => '/api/devices/{id}/locate', 'verb' => 'POST'],
		['name' => 'api#lostMode', 'url' => '/api/devices/{id}/lost', 'verb' => 'POST'],
		['name' => 'api#addHelper', 'url' => '/api/devices/{id}/helpers', 'verb' => 'POST'],
		['name' => 'api#removeHelper', 'url' => '/api/devices/{id}/helpers/{uid}', 'verb' => 'DELETE'],
		['name' => 'api#searchUsers', 'url' => '/api/users', 'verb' => 'GET'],

		// Phone (companion app, device token auth)
		['name' => 'device_api#hello', 'url' => '/device/hello', 'verb' => 'POST'],
		['name' => 'device_api#report', 'url' => '/device/report', 'verb' => 'POST'],
		['name' => 'device_api#poll', 'url' => '/device/poll', 'verb' => 'GET'],
	],
];
