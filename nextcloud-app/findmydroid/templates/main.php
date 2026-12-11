<?php
/** @var array $_ */
/** @var \OCP\IL10N $l */
$urlGenerator = \OCP\Server::get(\OCP\IURLGenerator::class);
?>
<div id="fmp-app"
	data-base="<?php p($urlGenerator->linkToRoute('findmydroid.page.index')); ?>"
	data-apk="<?php p($urlGenerator->linkToRouteAbsolute('findmydroid.page.apk')); ?>"
	data-uid="<?php p($_['uid']); ?>"
	data-tiles="<?php p($_['tiles']); ?>"
	data-attribution="<?php p($_['attribution']); ?>">

	<aside id="fmp-sidebar">
		<div class="fmp-sidebar-top">
			<button id="fmp-add" class="fmp-btn fmp-btn-primary fmp-btn-wide" type="button"><?php p($l->t('Add phone')); ?></button>
			<ul id="fmp-list" aria-label="<?php p($l->t('Phones')); ?>"></ul>
		</div>

		<nav class="fmp-links" aria-label="<?php p($l->t('About Find My Droid')); ?>">
			<ul>
				<li><a data-icon="download" href="<?php p($urlGenerator->linkToRouteAbsolute('findmydroid.page.apk')); ?>"><?php p($l->t('Get the Android app')); ?></a></li>
				<?php if (!empty($_['links']['fdroid'])): ?>
				<li><a data-icon="download" data-external href="<?php p($_['links']['fdroid']); ?>" target="_blank" rel="noopener noreferrer"><?php p($l->t('Get it on F-Droid')); ?></a></li>
				<?php endif; ?>
				<li><a data-icon="help" data-external href="<?php p($_['links']['github']); ?>" target="_blank" rel="noopener noreferrer"><?php p($l->t('Help and source code')); ?></a></li>
				<?php if (!empty($_['links']['store'])): ?>
				<li><a data-icon="store" data-external href="<?php p($_['links']['store']); ?>" target="_blank" rel="noopener noreferrer"><?php p($l->t('App store page')); ?></a></li>
				<?php endif; ?>
				<li><a data-icon="flag" data-external href="<?php p($_['links']['github']); ?>/issues" target="_blank" rel="noopener noreferrer"><?php p($l->t('Report a problem')); ?></a></li>
			</ul>
		</nav>
	</aside>

	<section id="fmp-main">
		<div id="fmp-map" aria-label="<?php p($l->t('Map')); ?>"></div>
		<div id="fmp-panel" hidden></div>
		<div id="fmp-welcome" hidden></div>
	</section>

	<dialog id="fmp-dialog"></dialog>
</div>
