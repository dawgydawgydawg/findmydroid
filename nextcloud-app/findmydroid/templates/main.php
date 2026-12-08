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
		<div class="fmp-sidebar-head">
			<h2><?php p($l->t('Phones')); ?></h2>
			<button id="fmp-add" class="fmp-btn fmp-btn-primary" type="button">+ <?php p($l->t('Add phone')); ?></button>
		</div>
		<ul id="fmp-list" aria-label="<?php p($l->t('Phones')); ?>"></ul>
		<p id="fmp-empty" class="fmp-muted" hidden><?php p($l->t('No phones yet. Add your phone, then install the companion app on it.')); ?></p>

		<nav class="fmp-links" aria-label="<?php p($l->t('About Find My Droid')); ?>">
			<h3><?php p($l->t('Android app')); ?></h3>
			<ul>
				<li><a href="<?php p($urlGenerator->linkToRouteAbsolute('findmydroid.page.apk')); ?>"><?php p($l->t('Download the APK')); ?></a></li>
				<?php if (!empty($_['links']['fdroid'])): ?>
				<li><a href="<?php p($_['links']['fdroid']); ?>" target="_blank" rel="noopener noreferrer"><?php p($l->t('Get it on F-Droid')); ?> ↗</a></li>
				<?php endif; ?>
			</ul>
			<h3><?php p($l->t('About')); ?></h3>
			<ul>
				<li><a href="<?php p($_['links']['github']); ?>" target="_blank" rel="noopener noreferrer"><?php p($l->t('Project page and help (GitHub)')); ?> ↗</a></li>
				<?php if (!empty($_['links']['store'])): ?>
				<li><a href="<?php p($_['links']['store']); ?>" target="_blank" rel="noopener noreferrer"><?php p($l->t('Nextcloud app store page')); ?> ↗</a></li>
				<?php endif; ?>
				<li><a href="<?php p($_['links']['github']); ?>/issues" target="_blank" rel="noopener noreferrer"><?php p($l->t('Report a problem')); ?> ↗</a></li>
			</ul>
		</nav>
	</aside>

	<section id="fmp-main">
		<div id="fmp-map" aria-label="<?php p($l->t('Map')); ?>"></div>
		<div id="fmp-panel" hidden></div>
	</section>

	<dialog id="fmp-dialog"></dialog>
</div>
