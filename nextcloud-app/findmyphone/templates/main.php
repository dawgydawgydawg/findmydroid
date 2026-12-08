<?php
/** @var array $_ */
/** @var \OCP\IL10N $l */
$urlGenerator = \OCP\Server::get(\OCP\IURLGenerator::class);
?>
<div id="fmp-app"
	data-base="<?php p($urlGenerator->linkToRoute('findmyphone.page.index')); ?>"
	data-apk="<?php p($urlGenerator->linkToRouteAbsolute('findmyphone.page.apk')); ?>"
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
	</aside>

	<section id="fmp-main">
		<div id="fmp-map" aria-label="<?php p($l->t('Map')); ?>"></div>
		<div id="fmp-panel" hidden></div>
	</section>

	<dialog id="fmp-dialog"></dialog>
</div>
