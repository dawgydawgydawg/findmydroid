/* Find My Droid – web UI. Plain JS, no build step. */
(function () {
	'use strict'

	const root = document.getElementById('fmp-app')
	if (!root) return

	const BASE = root.dataset.base.replace(/\/?$/, '/')
	const WEBROOT = BASE.replace(/apps\/findmydroid\/$/, '')
	const APK_URL = root.dataset.apk
	const ME = root.dataset.uid
	const t = (s, vars) => {
		const tr = (window.t ? window.t('findmydroid', s) : s)
		return vars ? tr.replace(/\{(\w+)\}/g, (m, k) => (k in vars ? vars[k] : m)) : tr
	}

	// --------------------------------------------------------------- icons

	// One line-icon set for the whole app (24 px grid, drawn with the text colour). class "f" = filled shape.
	const ICONS = {
		phone: '<rect x="6.75" y="2.75" width="10.5" height="18.5" rx="2.25"/><path d="M10.75 18h2.5"/>',
		sound: '<path d="M4 9.5h3l4.5-4v13l-4.5-4H4z"/><path d="M15 9.2a4 4 0 0 1 0 5.6"/><path d="M17.6 6.6a7.6 7.6 0 0 1 0 10.8"/>',
		locate: '<circle cx="12" cy="12" r="6.5"/><circle class="f" cx="12" cy="12" r="2.25"/><path d="M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3"/>',
		pin: '<path d="M12 21s-6.5-6.2-6.5-11a6.5 6.5 0 0 1 13 0c0 4.8-6.5 11-6.5 11z"/><circle cx="12" cy="10" r="2.25"/>',
		lock: '<path d="M7.75 11V8a4.25 4.25 0 0 1 8.5 0v3"/><rect x="5" y="11" width="14" height="9.5" rx="2"/><path d="M12 14.75v2"/>',
		clock: '<circle cx="12" cy="12" r="8.5"/><path d="M12 7.5V12l3 2"/>',
		target: '<circle cx="12" cy="12" r="8.5"/><circle cx="12" cy="12" r="4.25"/><circle class="f" cx="12" cy="12" r="1.25"/>',
		people: '<circle cx="9" cy="8.25" r="3.25"/><path d="M3 19.5c0-3 2.7-5 6-5s6 2 6 5"/><path d="M15.75 5.3a3.25 3.25 0 0 1 0 5.9"/><path d="M17.5 14.8c2.1.6 3.5 2.3 3.5 4.7"/>',
		plus: '<path d="M12 5v14M5 12h14"/>',
		download: '<path d="M12 4v11"/><path d="M7.5 11l4.5 4.5 4.5-4.5"/><path d="M5 19.5h14"/>',
		external: '<path d="M14 4.5h5.5V10"/><path d="M19.5 4.5l-8 8"/><path d="M17.5 14v4a1.5 1.5 0 0 1-1.5 1.5H6A1.5 1.5 0 0 1 4.5 18V8A1.5 1.5 0 0 1 6 6.5h4"/>',
		help: '<circle cx="12" cy="12" r="8.5"/><path d="M9.6 9.6a2.5 2.5 0 1 1 3.7 2.2c-.8.5-1.3 1-1.3 1.9"/><circle class="f" cx="12" cy="16.6" r="1"/>',
		store: '<path d="M4.5 9.5l1.2-5h12.6l1.2 5"/><path d="M4.5 9.5a2.5 2.5 0 0 0 5 0 2.5 2.5 0 0 0 5 0 2.5 2.5 0 0 0 5 0"/><path d="M5.75 12v7.5h12.5V12"/>',
		flag: '<path d="M5.5 21V4"/><path d="M5.5 4.5h12l-2.25 4 2.25 4h-12"/>',
		chevron: '<path d="M6.5 9.5l5.5 5.5 5.5-5.5"/>',
		stop: '<rect class="f" x="7" y="7" width="10" height="10" rx="2"/>',
		close: '<path d="M6.5 6.5l11 11M17.5 6.5l-11 11"/>',
		more: '<circle class="f" cx="5.5" cy="12" r="1.6"/><circle class="f" cx="12" cy="12" r="1.6"/><circle class="f" cx="18.5" cy="12" r="1.6"/>',
		pencil: '<path d="M4.5 19.5l1-4.2L16 4.8a1.75 1.75 0 0 1 2.5 0l.7.7a1.75 1.75 0 0 1 0 2.5L8.7 18.5z"/><path d="M14 6.8l3.2 3.2"/>',
		repair: '<path d="M19.5 12a7.5 7.5 0 0 1-13.1 5"/><path d="M4.5 12a7.5 7.5 0 0 1 13.1-5"/><path d="M17.75 3.25V7.5H13.5"/><path d="M6.25 20.75V16.5h4.25"/>',
		trash: '<path d="M4.75 7h14.5"/><path d="M9.5 7V5.25a1 1 0 0 1 1-1h3a1 1 0 0 1 1 1V7"/><path d="M6.75 7l.8 11.6a1.5 1.5 0 0 0 1.5 1.4h5.9a1.5 1.5 0 0 0 1.5-1.4L17.25 7"/><path d="M10.25 11v5M13.75 11v5"/>',
		leave: '<path d="M10 4.5H6A1.5 1.5 0 0 0 4.5 6v12A1.5 1.5 0 0 0 6 19.5h4"/><path d="M14.5 8l4 4-4 4"/><path d="M18.5 12H9.5"/>',
		search: '<circle cx="10.75" cy="10.75" r="6.25"/><path d="M15.5 15.5l4.5 4.5"/>',
		trail: '<circle cx="6" cy="17.5" r="2"/><circle cx="18" cy="6.5" r="2"/><path d="M8 17.5h7.25a3 3 0 0 0 0-6h-6.5a2.5 2.5 0 0 1 0-5H16"/>',
		check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
		copy: '<rect x="8.5" y="8.5" width="11" height="11" rx="2"/><path d="M15.5 8.5V6a1.5 1.5 0 0 0-1.5-1.5H6A1.5 1.5 0 0 0 4.5 6v8A1.5 1.5 0 0 0 6 15.5h2.5"/>',
	}
	const SVG = 'http://www.w3.org/2000/svg'

	function svg(inner, cls) {
		const s = document.createElementNS(SVG, 'svg')
		s.setAttribute('viewBox', '0 0 24 24')
		s.setAttribute('class', 'fmp-icon' + (cls ? ' ' + cls : ''))
		s.setAttribute('aria-hidden', 'true')
		s.setAttribute('focusable', 'false')
		s.innerHTML = inner // only ever the constants above or numbers
		return s
	}
	const icon = (name, cls) => svg(ICONS[name], cls)

	/**
	 * The picture of the link: this device, the line, and the cloud it reports to.
	 * Its colour is the only colour in the panel header, and it says the same thing as the status line under it.
	 */
	function linkArt(state) {
		const part = (box, inner, cls) => {
			const s = document.createElementNS(SVG, 'svg')
			s.setAttribute('viewBox', box)
			s.setAttribute('class', 'fmp-link-' + cls)
			s.innerHTML = inner // constants only
			return s
		}
		const mid = state === 'on' ? '<rect class="f" x="1" y="1" width="42" height="42"/><path class="t" d="M12 23l7 7 14-15"/>'
			: state === 'off' ? '<rect x="2.5" y="2.5" width="39" height="39"/><path class="x" d="M14 14l16 16M30 14l-16 16"/>'
				: state === 'saver' ? '<rect x="2.5" y="2.5" width="39" height="39"/><path class="x" d="M12 23l7 7 14-15"/>'
					: '<rect x="2.5" y="2.5" width="39" height="39"/>'
		return el('div', { class: 'fmp-link fmp-link-' + state, 'aria-hidden': 'true' },
			part('0 0 32 56', '<rect x="2" y="3" width="28" height="50" rx="3"/><path d="M12 45h8"/>', 'device'),
			el('span', { class: 'fmp-link-line' }),
			part('0 0 44 44', mid, 'mid'),
			el('span', { class: 'fmp-link-line' }),
			part('0 0 56 56', '<path transform="translate(-3 -4) scale(2.6)" stroke-width="1.15" d="M7 18.5a4.5 4.5 0 0 1-.6-8.96 5.75 5.75 0 0 1 11.1 1.2A3.9 3.9 0 0 1 17 18.5z"/>', 'cloud'))
	}

	/** battery outline, filled to the charge level */
	function batteryIcon(percent, cls) {
		const w = Math.max(1.5, Math.round(Math.min(100, Math.max(0, Number(percent) || 0)) / 100 * 12 * 10) / 10)
		return svg('<rect x="2.75" y="7.75" width="16.5" height="8.5" rx="2"/><path d="M21.75 10.75v2.5"/>'
			+ '<rect class="f" x="5" y="10" width="' + w + '" height="4" rx=".75"/>', cls)
	}

	// ------------------------------------------------------------- helpers

	function el(tag, attrs, ...children) {
		const e = document.createElement(tag)
		for (const [k, v] of Object.entries(attrs || {})) {
			if (v === undefined || v === null || v === false) continue
			if (k === 'class') e.className = v
			else if (k.startsWith('on')) e.addEventListener(k.slice(2), v)
			else if (k === 'text') e.textContent = v
			else e.setAttribute(k, v === true ? '' : v)
		}
		for (const c of children.flat()) {
			if (c === null || c === undefined || c === false) continue
			e.append(c instanceof Node ? c : document.createTextNode(String(c)))
		}
		return e
	}

	function token() {
		return document.head.dataset.requesttoken || (window.OC && window.OC.requestToken) || ''
	}

	// Nextcloud asks for the password again before sensitive actions (adding a phone, a new pairing code,
	// adding a helper, removing a phone). Its own dialog does the asking; then the request is sent again.
	function confirmPassword() {
		return new Promise((resolve, reject) => {
			const pc = window.OC && window.OC.PasswordConfirmation
			if (!pc || typeof pc.requirePasswordConfirmation !== 'function') {
				reject(new Error(t('Please confirm your password: reload the page and try again.')))
				return
			}
			pc.requirePasswordConfirmation(resolve, {}, () => reject(new Error(t('Password not confirmed'))))
		})
	}

	async function api(method, path, body, retried) {
		const opts = { method, headers: { requesttoken: token(), 'OCS-APIRequest': 'true', Accept: 'application/json' } }
		if (body !== undefined) {
			opts.headers['Content-Type'] = 'application/json'
			opts.body = JSON.stringify(body)
		}
		const r = await fetch(BASE + path, opts)
		let data = {}
		try { data = await r.json() } catch (e) { /* empty */ }
		if (r.status === 403 && !retried && /password confirmation/i.test(data.message || '')) {
			await confirmPassword()
			return api(method, path, body, true)
		}
		if (!r.ok) throw new Error(data.error || data.message || ('HTTP ' + r.status))
		return data
	}

	let serverOffset = 0 // server time - local time, seconds
	const now = () => Math.floor(Date.now() / 1000) + serverOffset

	function ago(ts) {
		if (!ts) return t('never')
		const s = Math.max(0, now() - ts)
		if (s < 60) return t('just now')
		if (s < 3600) return t('{n} min ago', { n: Math.floor(s / 60) })
		if (s < 86400) return t('{n} h ago', { n: Math.floor(s / 3600) })
		if (s < 7 * 86400) return t('{n} d ago', { n: Math.floor(s / 86400) })
		return new Date(ts * 1000).toLocaleDateString()
	}

	const capital = s => s.charAt(0).toUpperCase() + s.slice(1)
	const clockTime = ts => new Date(ts * 1000).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' })

	function distance(m) {
		if (m < 1000) return t('{n} m', { n: Math.round(m) })
		return t('{n} km', { n: (m / 1000).toFixed(m < 10000 ? 1 : 0) })
	}

	function toast(msg, error) {
		if (window.OC && OC.Notification && OC.Notification.showTemporary) {
			OC.Notification.showTemporary(msg, error ? { type: 'error' } : {})
			return
		}
		const n = el('div', { class: 'fmp-toast' + (error ? ' fmp-toast-error' : ''), role: 'status', text: msg })
		document.body.append(n)
		setTimeout(() => n.remove(), 4000)
	}

	async function act(fn, okMsg) {
		try {
			const r = await fn()
			if (okMsg) toast(okMsg)
			await refresh()
			return r
		} catch (e) {
			toast(e.message, true)
		}
	}

	/** a person's Nextcloud avatar, with their initial underneath while it loads or if there is none */
	function person(uid, name, cls) {
		const img = el('img', { src: WEBROOT + 'avatar/' + encodeURIComponent(uid) + '/64', alt: '', loading: 'lazy', onerror: e => e.target.remove() })
		return el('span', { class: 'fmp-person' + (cls ? ' ' + cls : ''), 'aria-hidden': 'true' }, (name || uid || '?').trim().charAt(0).toUpperCase(), img)
	}

	// ---------------------------------------------------------------- menus

	let openMenu = null

	function closeMenu() {
		if (!openMenu) return
		openMenu.menu.remove()
		openMenu.anchor.setAttribute('aria-expanded', 'false')
		openMenu = null
		renderPanel()
	}

	/** items: { label, icon, danger, checked, onclick } or { note } */
	function showMenu(anchor, items) {
		if (openMenu && openMenu.anchor === anchor) { closeMenu(); return }
		closeMenu()
		const menu = el('div', { class: 'fmp-menu', role: 'menu' }, items.filter(Boolean).map(it => it.note
			? el('div', { class: 'fmp-menu-note', text: it.note })
			: el('button', {
				type: 'button', role: it.checked === undefined ? 'menuitem' : 'menuitemradio', 'aria-checked': it.checked === undefined ? null : String(it.checked),
				class: 'fmp-menu-item' + (it.danger ? ' fmp-menu-danger' : ''),
				onclick: () => { closeMenu(); it.onclick() },
			}, it.icon ? icon(it.icon) : (it.checked !== undefined ? (it.checked ? icon('check') : el('span', { class: 'fmp-icon' })) : null), el('span', { text: it.label }))))
		root.append(menu)
		const a = anchor.getBoundingClientRect()
		const m = menu.getBoundingClientRect()
		const left = Math.min(Math.max(8, document.dir === 'rtl' ? a.left : a.right - m.width), window.innerWidth - m.width - 8)
		const top = a.bottom + 4 + m.height > window.innerHeight - 8 ? Math.max(8, a.top - m.height - 4) : a.bottom + 4
		menu.style.left = left + 'px'
		menu.style.top = top + 'px'
		anchor.setAttribute('aria-expanded', 'true')
		openMenu = { menu, anchor }
		const first = menu.querySelector('button')
		if (first) first.focus()
		menu.addEventListener('keydown', e => {
			const btns = [...menu.querySelectorAll('button')]
			const i = btns.indexOf(document.activeElement)
			if (e.key === 'ArrowDown') { e.preventDefault(); btns[(i + 1) % btns.length].focus() }
			if (e.key === 'ArrowUp') { e.preventDefault(); btns[(i - 1 + btns.length) % btns.length].focus() }
			if (e.key === 'Escape' || e.key === 'Tab') { e.preventDefault(); const back = openMenu && openMenu.anchor; closeMenu(); if (back && back.isConnected) back.focus() }
		})
	}
	document.addEventListener('pointerdown', e => {
		if (openMenu && !openMenu.menu.contains(e.target) && !openMenu.anchor.contains(e.target)) closeMenu()
	})
	window.addEventListener('resize', closeMenu)

	// ----------------------------------------------------------------- map

	const map = L.map('fmp-map', { zoomControl: false, worldCopyJump: true }).setView([20, 0], 2)
	L.control.zoom({ position: 'bottomleft' }).addTo(map)
	// when tiles come straight from a tile server, send our origin as Referer (Nextcloud's page policy is
	// no-referrer, and OpenStreetMap refuses browser tile requests without one)
	// updateWhenIdle + keepBuffer 0: only fetch tiles after a pan/zoom settles and don't
	// preload offscreen tiles, so a map load can't flood Nextcloud with tile requests at once.
	L.tileLayer(root.dataset.tiles, { maxZoom: 19, attribution: root.dataset.attribution, referrerPolicy: 'strict-origin-when-cross-origin', updateWhenIdle: true, keepBuffer: 0 }).addTo(map)

	const layers = {} // device id -> { marker, circle }
	let trail = null
	let trailCase = null
	let trailStart = null
	let trailPoints = []
	let fitted = {}

	/** written next to the selected phone on the map */
	function pinTag(d) {
		return [d.name, ago(d.location.time), d.location.acc ? '±' + distance(d.location.acc) : null].filter(Boolean).join(' · ')
	}

	function markerIcon(d) {
		const cls = ['fmp-pin']
		if (!d.online) cls.push('fmp-pin-off')
		if (d.ringing) cls.push('fmp-pin-ringing')
		if (d.lostMode) cls.push('fmp-pin-lost')
		if (d.tracking) cls.push('fmp-pin-live')
		if (d.id === selectedId) cls.push('fmp-pin-selected')
		// built as elements, never as an HTML string: the tag carries the phone's name
		const wrap = el('div', { class: 'fmp-pin-wrap' },
			el('div', { class: cls.join(' ') }),
			d.id === selectedId ? el('div', { class: 'fmp-pin-tag', text: pinTag(d) }) : null)
		return L.divIcon({ className: '', html: wrap, iconSize: [48, 48], iconAnchor: [24, 24] })
	}

	function drawDevices() {
		const seen = new Set()
		for (const d of devices) {
			if (!d.location) continue
			seen.add(d.id)
			const ll = [d.location.lat, d.location.lon]
			let lay = layers[d.id]
			if (!lay) {
				lay = layers[d.id] = {
					circle: L.circle(ll, { radius: d.location.acc || 0, weight: 1, fillOpacity: 0.1, opacity: 0.35, className: 'fmp-acc', interactive: false }).addTo(map),
					marker: L.marker(ll, { icon: markerIcon(d), keyboard: false }).addTo(map).on('click', () => select(d.id)),
					look: '',
				}
				lay.marker.bindTooltip(d.name, { direction: 'top', offset: [0, -26], className: 'fmp-tip' })
			}
			const sig = [d.online, d.ringing, d.lostMode, d.tracking, d.id === selectedId, d.id === selectedId ? pinTag(d) : ''].join()
			if (sig !== lay.look) { lay.marker.setIcon(markerIcon(d)); lay.look = sig } // a new icon restarts its animation
			lay.marker.setLatLng(ll).setZIndexOffset(d.id === selectedId ? 1000 : 0)
			lay.marker.setTooltipContent(d.name)
			lay.circle.setLatLng(ll).setRadius(d.location.acc || 0)
		}
		for (const id of Object.keys(layers)) {
			if (!seen.has(Number(id))) {
				map.removeLayer(layers[id].marker)
				map.removeLayer(layers[id].circle)
				delete layers[id]
			}
		}
	}

	/** the floating panel covers part of the map: keep the phone in the part that is visible */
	function viewPadding() {
		const panel = document.getElementById('fmp-panel')
		const floating = !panel.hidden && getComputedStyle(panel).position === 'absolute'
		const w = floating ? panel.offsetWidth + 24 : 0
		return document.dir === 'rtl' ? { paddingTopLeft: [w, 0] } : { paddingBottomRight: [w, 0] }
	}

	function focusDevice(d, force) {
		if (!d || !d.location) return
		const follow = force || !fitted[d.id] || d.tracking || d.lostMode || d.ringing
		if (!follow) return
		const ll = L.latLng(d.location.lat, d.location.lon)
		const pad = viewPadding()
		const shift = (pad.paddingBottomRight || pad.paddingTopLeft)[0] / 2 * (pad.paddingTopLeft ? -1 : 1)
		if (!fitted[d.id]) {
			const zoom = Math.max(map.getZoom(), d.location.acc && d.location.acc > 500 ? 14 : 17)
			map.setView(map.unproject(map.project(ll, zoom).add([shift, 0]), zoom), zoom)
			fitted[d.id] = true
		} else {
			const p = map.latLngToContainerPoint(ll)
			const size = map.getSize()
			const right = size.x - (pad.paddingBottomRight ? pad.paddingBottomRight[0] : 0)
			const left = pad.paddingTopLeft ? pad.paddingTopLeft[0] : 0
			const m = 60
			if (force || p.x < left + m || p.x > right - m || p.y < m || p.y > size.y - m) {
				map.panTo(map.unproject(map.project(ll).add([shift, 0])))
			}
		}
	}

	// --------------------------------------------------------------- state

	let devices = []
	let selectedId = null
	let historyHours = 24
	let commands = []
	let historyFor = null
	let lastHistoryTime = 0
	let loaded = false

	const selected = () => devices.find(d => d.id === selectedId) || null

	async function refresh() {
		const data = await api('GET', 'api/devices')
		serverOffset = data.serverTime - Math.floor(Date.now() / 1000)
		devices = data.devices
		loaded = true
		if (selectedId === null || !selected()) {
			const hash = location.hash.match(/^#device-(\d+)$/)
			const want = hash ? Number(hash[1]) : null
			selectedId = (devices.find(d => d.id === want) || devices[0] || {}).id ?? null
		}
		renderList()
		drawDevices()
		const d = selected()
		if (d) await Promise.all([loadHistory(d), loadCommands(d)])
		renderPanel()
		if (d) focusDevice(d)
	}

	async function loadHistory(d) {
		if (historyFor !== d.id + ':' + historyHours) {
			historyFor = d.id + ':' + historyHours
			trailPoints = []
			lastHistoryTime = 0
		}
		const res = await api('GET', 'api/devices/' + d.id + '/history?hours=' + historyHours + '&since=' + (lastHistoryTime + 1))
		const before = trailPoints.length
		for (const p of res.locations) {
			trailPoints.push([p.lat, p.lon])
			lastHistoryTime = Math.max(lastHistoryTime, p.time)
		}
		if (trail && before === trailPoints.length && trailPoints.length > 1) return
		for (const layer of [trail, trailCase, trailStart]) if (layer) map.removeLayer(layer)
		trail = trailCase = trailStart = null
		if (trailPoints.length > 1) {
			// a white casing under the coloured line keeps the trail readable on any map
			trailCase = L.polyline(trailPoints, { className: 'fmp-trail-case', weight: 9, opacity: 0.9, lineCap: 'round', lineJoin: 'round', interactive: false }).addTo(map)
			trail = L.polyline(trailPoints, { className: 'fmp-trail', weight: 4.5, opacity: 1, lineCap: 'round', lineJoin: 'round', interactive: false }).addTo(map)
			trailStart = L.circleMarker(trailPoints[0], { className: 'fmp-trail-start', radius: 4, weight: 2, fillOpacity: 1, interactive: false }).addTo(map)
		}
	}

	async function loadCommands(d) {
		commands = (await api('GET', 'api/devices/' + d.id + '/commands')).commands
	}

	function select(id) {
		if (selectedId === id) {
			focusDevice(selected(), true)
			return
		}
		closeMenu()
		selectedId = id
		lostDraft = null
		history.replaceState(null, '', '#device-' + id)
		fitted[id] = false
		refresh().then(() => focusDevice(selected(), true)).catch(e => toast(e.message, true))
	}

	// ------------------------------------------------------------- sidebar

	/** what the phone is doing right now, in a word: [css state, label] */
	function presence(d) {
		if (!d.paired) return ['new', t('Not paired yet')]
		if (d.online) return ['on', t('Online')]
		if (d.instant) return ['off', t('Offline')]
		return ['saver', t('Battery saver')]
	}

	function listStatus(d) {
		const [state, label] = presence(d)
		if (d.ringing) return t('Ringing now')
		if (d.lostMode) return t('Lost mode')
		if (d.tracking) return t('Live location')
		if (state === 'off' || state === 'saver') return t('Seen {when}', { when: ago(d.lastContact) })
		return label
	}

	let listSig = ''
	function renderList() {
		const sig = JSON.stringify([devices, selectedId, Math.floor(now() / 60)])
		if (sig === listSig) return
		listSig = sig
		const list = document.getElementById('fmp-list')
		list.replaceChildren(...devices.map(d => {
			const [state] = presence(d)
			const alert = d.ringing || d.lostMode
			return el('li', {},
				el('button', {
					type: 'button',
					class: 'fmp-item' + (d.id === selectedId ? ' fmp-item-active' : '') + (alert ? ' fmp-item-alert' : ''),
					'aria-current': d.id === selectedId ? 'true' : null,
					onclick: () => select(d.id),
				},
				// the mark: connected, not connected, or busy with something that was asked of it
				el('span', { class: 'fmp-state fmp-state-' + (d.ringing || d.tracking || d.lostMode ? 'act' : state) + (d.ringing ? ' fmp-state-pulse' : '') }),
				el('span', { class: 'fmp-item-text' },
					el('span', { class: 'fmp-item-name', text: d.name }),
					el('span', { class: 'fmp-item-status', text: [d.role === 'helper' ? d.ownerName : null, listStatus(d)].filter(Boolean).join(' · ') }),
				),
				d.battery !== null && d.battery !== undefined
					? el('span', { class: 'fmp-item-battery' + (d.battery <= 15 && !d.charging ? ' fmp-low' : ''), title: d.charging ? t('Charging') : null }, d.battery + '%', batteryIcon(d.battery))
					: null,
				),
			)
		}))
		renderWelcome()
	}

	function renderWelcome() {
		const w = document.getElementById('fmp-welcome')
		const show = loaded && devices.length === 0
		w.hidden = !show
		if (!show || w.childElementCount) return
		w.append(el('div', { class: 'fmp-welcome-card' },
			el('h2', { text: t('Find your phone from here') }),
			el('p', { text: t('See it on the map, make it ring even on silent, or lock it with a message. Add your phone, then install the Android app on it.') }),
			el('button', { type: 'button', class: 'fmp-btn fmp-btn-primary', onclick: addPhone }, icon('plus'), t('Add phone')),
		))
	}

	// --------------------------------------------------------------- panel

	let ringSeconds = 300
	let lostDraft = null // keeps what the user is typing across refreshes
	const ui = { lostOpen: false, activityOpen: false }
	const DURATIONS = [[60, t('1 min')], [300, t('5 min')], [600, t('10 min')], [1800, t('30 min')]]
	const durationLabel = s => (DURATIONS.find(([v]) => v === s) || [0, ''])[1]

	let panelSig = ''
	function renderPanel(force) {
		const panel = document.getElementById('fmp-panel')
		const d = selected()
		if (!d) {
			panel.hidden = true
			panelSig = ''
			return
		}
		if (openMenu) return // don't pull a menu out from under the pointer
		const sig = JSON.stringify([d, devices.length, commands.slice(0, 8), trailPoints.length, historyHours, ringSeconds, ui, Math.floor(now() / 60)])
		if (sig === panelSig && !force) return
		// don't rebuild while the user is typing in the panel
		const active = document.activeElement
		if (!force && active && panel.contains(active) && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA')) return
		panelSig = sig
		panel.hidden = false
		panel.replaceChildren(panelContent(d))
	}

	const stat = (label, value, cls) => el('div', { class: 'fmp-stat' + (cls ? ' ' + cls : '') },
		el('div', { class: 'fmp-stat-label', text: label }), el('div', { class: 'fmp-stat-value', text: value }))

	function panelContent(d) {
		const isOwner = d.role === 'owner'
		const frag = document.createDocumentFragment()
		const post = (path, body, msg) => act(() => api('POST', 'api/devices/' + d.id + '/' + path, body), msg)

		// --- who and how it is: name, model, the picture of its link, and one line that says the same in words
		const [state, label] = presence(d)
		const detail = state === 'on' ? t('rings within seconds')
			: state === 'off' ? t('last seen {when}', { when: ago(d.lastContact) })
				: state === 'saver' ? t('checked in {when}', { when: ago(d.lastContact) })
					: t('waiting for the phone')
		const model = [d.role === 'helper' ? t('{name}\'s phone', { name: d.ownerName }) : null, d.model].filter(Boolean).join(' · ') || t('Android phone')
		const more = el('button', { type: 'button', class: 'fmp-btn fmp-btn-icon', 'aria-label': t('More actions'), title: t('More actions'), 'aria-haspopup': 'menu', 'aria-expanded': 'false' }, icon('more'))
		more.addEventListener('click', () => showMenu(more, isOwner ? [
			{ label: t('Rename'), icon: 'pencil', onclick: () => rename(d) },
			{ label: t('Pair again'), icon: 'repair', onclick: () => repair(d) },
			{ label: t('Remove phone'), icon: 'trash', danger: true, onclick: () => remove(d) },
			d.appVersion ? { note: t('Android app {v}', { v: d.appVersion }) } : null,
		] : [
			{ label: t('Stop helping with this phone'), icon: 'leave', danger: true, onclick: () => confirmDo(t('Stop helping?'), t('{name} disappears from your list. {owner} can add you again.', { name: d.name, owner: d.ownerName }), t('Stop helping'), () => act(() => api('DELETE', 'api/devices/' + d.id + '/helpers/' + encodeURIComponent(ME)), t('Removed'))) },
		]))
		frag.append(el('header', { class: 'fmp-ph' },
			el('div', { class: 'fmp-ph-top' },
				el('span', { class: 'fmp-cap', text: t('Phone {n} of {total}', { n: devices.indexOf(d) + 1, total: devices.length }) }),
				el('button', { type: 'button', class: 'fmp-btn fmp-btn-icon', 'aria-label': t('Center map on phone'), title: t('Center map on phone'), disabled: !d.location, onclick: () => focusDevice(d, true) }, icon('locate')),
				more,
			),
			el('h2', { text: d.name }),
			el('p', { class: 'fmp-ph-sub', text: model }),
			linkArt(state),
			el('div', { class: 'fmp-ph-tags' },
				el('span', { class: 'fmp-ph-status' }, el('span', { class: 'fmp-state fmp-state-' + state }), label + ' · ' + (d.ringing ? t('ringing now') : detail)),
				d.lostMode ? el('span', { class: 'fmp-tag-lost', text: t('Lost') }) : null),
		))
		const body = el('div', { class: 'fmp-pb' })
		frag.append(body)

		if (!d.paired && isOwner) {
			body.append(el('div', { class: 'fmp-notice' },
				el('p', { text: t('This phone has not connected yet. Pairing codes stop working after 1 hour.') }),
				el('button', { type: 'button', class: 'fmp-btn', onclick: () => repair(d) }, t('New pairing code')),
			))
		}

		const hasBattery = d.battery !== null && d.battery !== undefined
		const low = hasBattery && d.battery <= 15 && !d.charging ? 'fmp-low' : ''
		const stats = el('div', { class: 'fmp-stats' })
		stats.append(stat(d.charging ? t('Charging') : t('Battery'), hasBattery ? d.battery + '%' : '–', low))
		stats.append(
			stat(t('Located'), d.location ? capital(ago(d.location.time)) : t('Not yet')),
			stat(t('Accuracy'), d.location && d.location.acc ? '±' + distance(d.location.acc) : '–'),
			stat(t('Last contact'), capital(ago(d.lastContact))))
		body.append(stats)

		// --- the two things people come here for
		const tile = (cls, ic, title, sub, onclick, opt) => el('div', { class: 'fmp-tile ' + cls + (opt ? ' fmp-tile-has-opt' : '') },
			el('button', { type: 'button', class: 'fmp-tile-main', onclick },
				el('span', { class: 'fmp-tile-blob' }, icon(ic)), el('span', { class: 'fmp-tile-title', text: title }), el('span', { class: 'fmp-tile-sub', text: sub })),
			opt)
		let ringTile
		if (d.ringing) {
			ringTile = tile('fmp-tile-ring fmp-tile-alert', 'stop', t('Stop ringing'), t('Ringing now'), () => post('stop', undefined, t('Stop sent')))
		} else {
			const pick = el('button', { type: 'button', class: 'fmp-tile-opt', 'aria-label': t('Ring for {time}', { time: durationLabel(ringSeconds) }), 'aria-haspopup': 'menu', 'aria-expanded': 'false' }, durationLabel(ringSeconds), icon('chevron'))
			pick.addEventListener('click', () => showMenu(pick, DURATIONS.map(([v, label]) => ({ label, checked: v === ringSeconds, onclick: () => { ringSeconds = v; renderPanel() } }))))
			ringTile = tile('fmp-tile-ring', 'sound', t('Ring'), t('Loud, even on silent'), () => post('ring', { seconds: ringSeconds }, t('Ring sent to the phone')), pick)
		}
		const trackTile = d.tracking
			? tile('fmp-tile-locate fmp-tile-on', 'locate', t('Stop locating'), t('Until {time}', { time: clockTime(d.trackingUntil) }),
				() => post('locate', { seconds: 0 }, t('Stopping live location')))
			: tile('fmp-tile-locate', 'locate', t('Locate live'), t('10 min'),
				() => { fitted[d.id] = false; post('locate', { seconds: 600 }, t('Asking the phone for its live location')) })
		body.append(el('div', { class: 'fmp-tiles' }, ringTile, trackTile))

		// --- lost mode
		body.append(lostSection(d, post))

		// --- trail
		const HOURS = [[1, t('1 h')], [6, t('6 h')], [24, t('24 h')], [168, t('7 d')]]
		body.append(el('div', { class: 'fmp-row fmp-row-split fmp-trail-row' },
			el('span', { class: 'fmp-row-label', id: 'fmp-trail-label', title: t('{n} points', { n: trailPoints.length }) }, icon('trail'), t('Trail on map')),
			el('div', { class: 'fmp-seg', role: 'radiogroup', 'aria-labelledby': 'fmp-trail-label' }, HOURS.map(([v, label]) =>
				el('button', { type: 'button', role: 'radio', 'aria-checked': String(v === historyHours), class: v === historyHours ? 'fmp-seg-on' : null, onclick: () => { historyHours = v; refresh().catch(e => toast(e.message, true)) } }, label))),
		))

		// --- helpers
		if (isOwner) body.append(helpersSection(d))

		// --- activity
		if (commands.length) {
			const names = { ring: [t('Ring'), 'sound'], stop: [t('Stop ringing'), 'stop'], track: [t('Locate live'), 'locate'] }
			const states = { pending: t('Waiting for phone'), delivered: t('Received'), done: t('Done'), failed: t('Failed'), expired: t('Not delivered') }
			const marks = { pending: 'new', delivered: 'act', done: 'on', failed: 'off', expired: 'off' }
			const toggle = el('button', { type: 'button', class: 'fmp-section-toggle', 'aria-expanded': String(ui.activityOpen), onclick: () => { ui.activityOpen = !ui.activityOpen; renderPanel() } },
				el('span', { text: t('Recent activity') }), icon('chevron'))
			body.append(el('section', { class: 'fmp-section fmp-activity' }, toggle,
				ui.activityOpen ? el('ul', { class: 'fmp-log' }, commands.slice(0, 8).map(c => {
					const stopTrack = c.type === 'track' && c.payload && c.payload.seconds === 0
					const [name, ic] = stopTrack ? [t('Stop live location'), 'stop'] : (names[c.type] || [c.type, 'phone'])
					return el('li', {}, icon(ic),
						el('div', { class: 'fmp-log-text' },
							el('div', { text: name }),
							el('div', { class: 'fmp-muted fmp-small', text: [c.by, ago(c.created), c.result].filter(Boolean).join(' · ') })),
						el('span', { class: 'fmp-log-state fmp-log-' + c.status }, el('span', { class: 'fmp-state fmp-state-' + (marks[c.status] || 'new') }), states[c.status] || c.status))
				})) : null))
		}
		return frag
	}

	function lostSection(d, post) {
		const open = d.lostMode || ui.lostOpen
		const head = d.lostMode
			? el('div', { class: 'fmp-lost-head' }, icon('lock'), el('div', {}, el('strong', { text: t('Lost mode is on') }), el('div', { class: 'fmp-small', text: t('The device shows your message and keeps sending its location.') })),
				el('span', { class: 'fmp-tag-lost', text: t('Lost') }))
			: el('button', { type: 'button', class: 'fmp-lost-head', 'aria-expanded': String(open), onclick: () => { ui.lostOpen = !ui.lostOpen; renderPanel(true) } },
				icon('lock'), el('div', {}, el('strong', { text: t('Lost mode') }), el('div', { class: 'fmp-muted fmp-small fmp-lost-sub', text: t('Show a message, keep tracking') })),
				el('span', { class: 'fmp-lost-state', text: t('Off') }), icon('chevron', 'fmp-chev'))
		if (!open) return el('section', { class: 'fmp-lost' }, head)
		const msg = el('textarea', {
			rows: 2, maxlength: 500, 'aria-label': t('Message on the lock screen'), placeholder: t('Message for whoever finds this device, for example: "Please call 555-0100."'),
			oninput: e => { lostDraft = e.target.value },
		})
		msg.value = lostDraft !== null ? lostDraft : (d.lostMessage || '')
		const done = () => { lostDraft = null; ui.lostOpen = false }
		return el('section', { class: 'fmp-lost' + (d.lostMode ? ' fmp-lost-on' : ' fmp-lost-open') }, head, msg,
			el('div', { class: 'fmp-row' }, d.lostMode ? [
				el('button', { type: 'button', class: 'fmp-btn fmp-btn-primary', onclick: () => post('lost', { enabled: false }, t('Lost mode turned off')).then(done) }, t('Turn off lost mode')),
				el('button', { type: 'button', class: 'fmp-btn fmp-btn-plain', onclick: () => post('lost', { enabled: true, message: msg.value }, t('Message updated')).then(done) }, t('Update message')),
			] : [
				el('button', { type: 'button', class: 'fmp-btn fmp-btn-danger', onclick: () => post('lost', { enabled: true, message: msg.value }, t('Lost mode turned on')).then(done) }, t('Turn on lost mode')),
				el('button', { type: 'button', class: 'fmp-btn fmp-btn-plain', onclick: () => { lostDraft = null; ui.lostOpen = false; renderPanel(true) } }, t('Cancel')),
			]))
	}

	function helpersSection(d) {
		const results = el('ul', { class: 'fmp-suggest', role: 'listbox' })
		let timer = null
		const input = el('input', {
			type: 'text', placeholder: t('Add a person…'), 'aria-label': t('Add a person by name'), autocomplete: 'off',
			oninput: e => {
				clearTimeout(timer)
				const q = e.target.value.trim()
				if (!q) { results.replaceChildren(); return }
				timer = setTimeout(async () => {
					try {
						const r = await api('GET', 'api/users?search=' + encodeURIComponent(q))
						const already = new Set(d.helpers.map(h => h.uid))
						results.replaceChildren(...r.users.filter(u => !already.has(u.uid)).map(u => el('li', {},
							el('button', {
								type: 'button', class: 'fmp-suggest-item',
								onclick: () => { input.value = ''; results.replaceChildren(); act(() => api('POST', 'api/devices/' + d.id + '/helpers', { uid: u.uid }), t('{name} can now help find this phone', { name: u.name })) },
							}, person(u.uid, u.name), el('span', { text: u.name }), el('span', { class: 'fmp-muted fmp-small', text: u.uid })),
						)))
						if (!results.children.length) results.append(el('li', { class: 'fmp-muted fmp-small fmp-suggest-none', text: t('Nobody found') }))
					} catch (err) { toast(err.message, true) }
				}, 250)
			},
		})
		return el('section', { class: 'fmp-section fmp-people' },
			el('h3', { class: 'fmp-section-title' }, t('People who can help')),
			el('p', { class: 'fmp-muted fmp-small fmp-section-hint', text: t('They can see this phone, ring it and turn on lost mode. You are notified when they do.') }),
			d.helpers.length ? el('ul', { class: 'fmp-helpers' }, d.helpers.map(h => el('li', {},
				person(h.uid, h.name),
				el('span', { class: 'fmp-helper-name', text: h.name }),
				el('button', { type: 'button', class: 'fmp-btn fmp-btn-icon', 'aria-label': t('Remove {name}', { name: h.name }), title: t('Remove {name}', { name: h.name }), onclick: () => act(() => api('DELETE', 'api/devices/' + d.id + '/helpers/' + encodeURIComponent(h.uid)), t('Removed')) }, icon('close')),
			))) : null,
			el('div', { class: 'fmp-search' }, icon('search'), input, results),
		)
	}

	// ------------------------------------------------------------- dialogs

	const dialog = document.getElementById('fmp-dialog')

	function openDialog(cls, ...content) {
		dialog.className = cls || ''
		dialog.replaceChildren(el('div', { class: 'fmp-dialog-body' }, ...content))
		if (!dialog.open) dialog.showModal()
	}
	const closeDialog = () => dialog.close()

	function confirmDo(title, question, yes, fn, danger = true) {
		openDialog('fmp-dialog-small',
			el('h2', { text: title }),
			el('p', { text: question }),
			el('div', { class: 'fmp-row fmp-row-end' },
				el('button', { type: 'button', class: 'fmp-btn fmp-btn-plain', onclick: closeDialog }, t('Cancel')),
				el('button', { type: 'button', class: 'fmp-btn ' + (danger ? 'fmp-btn-danger' : 'fmp-btn-primary'), onclick: () => { closeDialog(); fn() } }, yes),
			),
		)
	}

	function qr(text) {
		const q = qrcode(0, 'M')
		q.addData(text)
		q.make()
		const box = el('div', { class: 'fmp-qr', role: 'img', 'aria-label': t('QR code') })
		box.innerHTML = q.createSvgTag({ cellSize: 4, margin: 2, scalable: true })
		return box
	}

	function showPairing(d, pairing) {
		const link = el('input', { type: 'text', readonly: true, value: pairing.link, class: 'fmp-copy', 'aria-label': t('Pairing link'), onfocus: e => e.target.select() })
		openDialog('fmp-dialog-wide',
			el('h2', { text: t('Set up {name}', { name: d.name }) }),
			el('p', { class: 'fmp-muted', text: t('Two steps, both done on the phone itself.') }),
			el('ol', { class: 'fmp-steps' },
				el('li', { class: 'fmp-step' },
					el('h3', {}, el('span', { class: 'fmp-step-n', text: '1' }), t('Install the app')),
					qr(APK_URL),
					el('p', { class: 'fmp-small fmp-muted' }, t('Scan with the phone camera, or open'), ' ', el('a', { href: APK_URL, text: t('this link') }), ' ', t('on the phone. Allow installing from the browser when Android asks.')),
				),
				el('li', { class: 'fmp-step' },
					el('h3', {}, el('span', { class: 'fmp-step-n', text: '2' }), t('Pair it')),
					qr(pairing.link),
					el('p', { class: 'fmp-small fmp-muted' }, t('Scan with the phone camera and open it with Find My Droid. Reading this on the phone? Tap'), ' ', el('a', { href: pairing.link, text: t('pair this phone') }), '.'),
				),
			),
			el('p', { class: 'fmp-notice fmp-small' }, icon('lock'), el('span', { text: t('Keep the pairing code to yourself. It is shown only now and works once, within the next hour. If it runs out, choose "Pair again".') })),
			el('details', { class: 'fmp-small fmp-cantscan' }, el('summary', {}, t('Can\'t scan? Copy the pairing link')), link),
			el('div', { class: 'fmp-row fmp-row-end' }, el('button', { type: 'button', class: 'fmp-btn fmp-btn-primary', onclick: () => { closeDialog(); refresh() } }, t('Done'))),
		)
	}

	function nameDialog(title, hint, value, yes, fn) {
		const name = el('input', { type: 'text', maxlength: 128, placeholder: t('For example: My Pixel'), value, required: true })
		openDialog('fmp-dialog-small', el('form', { onsubmit: e => { e.preventDefault(); fn(name.value) } },
			el('h2', { text: title }),
			hint ? el('p', { class: 'fmp-muted', text: hint }) : null,
			el('label', { class: 'fmp-label' }, t('Name'), name),
			el('div', { class: 'fmp-row fmp-row-end' },
				el('button', { type: 'button', class: 'fmp-btn fmp-btn-plain', onclick: closeDialog }, t('Cancel')),
				el('button', { type: 'submit', class: 'fmp-btn fmp-btn-primary' }, yes),
			)))
		name.select()
	}

	function addPhone() {
		nameDialog(t('Add a phone'), t('Give it a name you will recognise in the list.'), null, t('Continue'), async name => {
			try {
				const r = await api('POST', 'api/devices', { name })
				selectedId = r.device.id
				showPairing(r.device, r.pairing)
				refresh()
			} catch (err) { toast(err.message, true) }
		})
	}

	function repair(d) {
		confirmDo(t('Pair {name} again?', { name: d.name }), t('This makes a new pairing code. The phone stops responding until you pair it with the new code.'), t('New pairing code'), async () => {
			try {
				const r = await api('POST', 'api/devices/' + d.id + '/pair')
				showPairing(d, r.pairing)
				refresh()
			} catch (e) { toast(e.message, true) }
		}, false)
	}

	function rename(d) {
		nameDialog(t('Rename phone'), null, d.name, t('Save'), name => { closeDialog(); act(() => api('PUT', 'api/devices/' + d.id, { name }), t('Renamed')) })
	}

	function remove(d) {
		confirmDo(t('Remove {name}?', { name: d.name }), t('Its location history is deleted, and the app on the phone stops working until you pair it again.'), t('Remove phone'), () => {
			selectedId = null
			act(() => api('DELETE', 'api/devices/' + d.id), t('Phone removed'))
		})
	}

	const add = document.getElementById('fmp-add')
	add.prepend(icon('plus'))
	add.addEventListener('click', addPhone)
	dialog.addEventListener('click', e => { if (e.target === dialog) closeDialog() })
	for (const a of root.querySelectorAll('.fmp-links a')) {
		a.prepend(icon(a.dataset.icon))
		if (a.dataset.external !== undefined) a.append(icon('external', 'fmp-ext'))
	}

	// --------------------------------------------------------------- loop

	let busy = false
	async function tick() {
		if (busy || document.hidden || dialog.open) return
		busy = true
		try { await refresh() } catch (e) { /* network blip; next tick retries */ } finally { busy = false }
	}
	window.addEventListener('hashchange', () => {
		const m = location.hash.match(/^#device-(\d+)$/)
		if (m) select(Number(m[1]))
	})
	document.addEventListener('visibilitychange', tick)
	setInterval(tick, 3000)
	refresh().catch(e => toast(e.message, true))
})()
