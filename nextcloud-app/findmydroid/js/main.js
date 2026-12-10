/* Find My Droid – web UI. Plain JS, no build step. */
(function () {
	'use strict'

	const root = document.getElementById('fmp-app')
	if (!root) return

	const BASE = root.dataset.base.replace(/\/?$/, '/')
	const APK_URL = root.dataset.apk
	const ME = root.dataset.uid
	const t = (s, vars) => {
		const tr = (window.t ? window.t('findmydroid', s) : s)
		return vars ? tr.replace(/\{(\w+)\}/g, (m, k) => (k in vars ? vars[k] : m)) : tr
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
		if (s < 15) return t('just now')
		if (s < 60) return t('{n} s ago', { n: s })
		if (s < 3600) return t('{n} min ago', { n: Math.floor(s / 60) })
		if (s < 86400) return t('{n} h ago', { n: Math.floor(s / 3600) })
		return new Date(ts * 1000).toLocaleString()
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

	// ----------------------------------------------------------------- map

	const map = L.map('fmp-map', { zoomControl: true, worldCopyJump: true }).setView([20, 0], 2)
	// when tiles come straight from a tile server, send our origin as Referer (Nextcloud's page policy is
	// no-referrer, and OpenStreetMap refuses browser tile requests without one)
	L.tileLayer(root.dataset.tiles, { maxZoom: 19, attribution: root.dataset.attribution, referrerPolicy: 'strict-origin-when-cross-origin' }).addTo(map)

	const layers = {} // device id -> { marker, circle }
	let trail = null
	let trailPoints = []
	let fitted = {}

	function markerIcon(d) {
		const cls = ['fmp-pin']
		if (d.ringing) cls.push('fmp-pin-ringing')
		if (d.lostMode) cls.push('fmp-pin-lost')
		if (d.id === selectedId) cls.push('fmp-pin-selected')
		return L.divIcon({
			className: '',
			html: '<div class="' + cls.join(' ') + '"><span></span></div>',
			iconSize: [28, 28],
			iconAnchor: [14, 14],
		})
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
					circle: L.circle(ll, { radius: d.location.acc || 0, weight: 1, fillOpacity: 0.12, className: 'fmp-acc' }).addTo(map),
					marker: L.marker(ll, { icon: markerIcon(d), keyboard: false }).addTo(map).on('click', () => select(d.id)),
				}
				lay.marker.bindTooltip(d.name, { direction: 'top', offset: [0, -12] })
			}
			lay.marker.setLatLng(ll).setIcon(markerIcon(d))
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

	function focusDevice(d, force) {
		if (!d || !d.location) return
		const follow = force || !fitted[d.id] || d.tracking || d.lostMode || d.ringing
		if (!follow) return
		const ll = L.latLng(d.location.lat, d.location.lon)
		if (!fitted[d.id]) {
			map.setView(ll, Math.max(map.getZoom(), d.location.acc && d.location.acc > 500 ? 14 : 17))
			fitted[d.id] = true
		} else if (!map.getBounds().pad(-0.2).contains(ll)) {
			map.panTo(ll)
		}
	}

	// --------------------------------------------------------------- state

	let devices = []
	let selectedId = null
	let historyHours = 24
	let commands = []
	let historyFor = null
	let lastHistoryTime = 0

	const selected = () => devices.find(d => d.id === selectedId) || null

	async function refresh() {
		const data = await api('GET', 'api/devices')
		serverOffset = data.serverTime - Math.floor(Date.now() / 1000)
		devices = data.devices
		if (selectedId === null || !selected()) {
			const hash = location.hash.match(/^#device-(\d+)$/)
			const want = hash ? Number(hash[1]) : null
			selectedId = (devices.find(d => d.id === want) || devices[0] || {}).id ?? null
		}
		renderList()
		drawDevices()
		const d = selected()
		if (d) {
			await Promise.all([loadHistory(d), loadCommands(d)])
			focusDevice(d)
		}
		renderPanel()
	}

	async function loadHistory(d) {
		if (historyFor !== d.id + ':' + historyHours) {
			historyFor = d.id + ':' + historyHours
			trailPoints = []
			lastHistoryTime = 0
		}
		const res = await api('GET', 'api/devices/' + d.id + '/history?hours=' + historyHours + '&since=' + (lastHistoryTime + 1))
		for (const p of res.locations) {
			trailPoints.push([p.lat, p.lon])
			lastHistoryTime = Math.max(lastHistoryTime, p.time)
		}
		if (trail) map.removeLayer(trail)
		trail = trailPoints.length > 1 ? L.polyline(trailPoints, { className: 'fmp-trail', weight: 3, opacity: 0.7 }).addTo(map) : null
	}

	async function loadCommands(d) {
		commands = (await api('GET', 'api/devices/' + d.id + '/commands')).commands
	}

	function select(id) {
		if (selectedId === id) {
			focusDevice(selected(), true)
			return
		}
		selectedId = id
		history.replaceState(null, '', '#device-' + id)
		fitted[id] = false
		refresh().then(() => focusDevice(selected(), true))
	}

	// ------------------------------------------------------------- sidebar

	function statusLine(d) {
		const bits = []
		if (!d.paired) bits.push(t('Waiting for pairing'))
		else if (d.online) bits.push(t('Online'))
		else bits.push(t('Seen {when}', { when: ago(d.lastContact) }))
		if (d.battery !== null && d.battery !== undefined) bits.push((d.charging ? '⚡' : '') + d.battery + '%')
		return bits.join(' · ')
	}

	function renderList() {
		const list = document.getElementById('fmp-list')
		list.replaceChildren(...devices.map(d => el('li', {},
			el('button', {
				type: 'button',
				class: 'fmp-item' + (d.id === selectedId ? ' fmp-item-active' : ''),
				'aria-current': d.id === selectedId ? 'true' : null,
				onclick: () => select(d.id),
			},
			el('span', { class: 'fmp-dot ' + (d.online ? 'fmp-dot-on' : d.paired ? 'fmp-dot-off' : 'fmp-dot-new') }),
			el('span', { class: 'fmp-item-text' },
				el('span', { class: 'fmp-item-name', text: d.name }),
				d.role === 'helper' ? el('span', { class: 'fmp-item-owner', text: t('{name}\'s phone', { name: d.ownerName }) }) : null,
				el('span', { class: 'fmp-item-status', text: statusLine(d) }),
			),
			d.ringing ? el('span', { class: 'fmp-badge fmp-badge-ring', text: t('Ringing') }) : null,
			d.lostMode ? el('span', { class: 'fmp-badge fmp-badge-lost', text: t('Lost') }) : null,
			),
		)))
		document.getElementById('fmp-empty').hidden = devices.length > 0
	}

	// --------------------------------------------------------------- panel

	let ringSeconds = 300
	let lostDraft = null // keeps what the user is typing across refreshes

	function renderPanel() {
		const panel = document.getElementById('fmp-panel')
		const d = selected()
		if (!d) {
			panel.hidden = true
			return
		}
		// don't rebuild while the user is typing in the panel
		const active = document.activeElement
		if (active && panel.contains(active) && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA' || active.tagName === 'SELECT')) {
			updateLiveBits(d)
			return
		}
		panel.hidden = false
		panel.replaceChildren(panelContent(d))
	}

	function updateLiveBits(d) {
		const s = document.getElementById('fmp-panel-status')
		if (s) s.replaceChildren(...statusChips(d))
	}

	function statusChips(d) {
		const chips = []
		if (!d.paired) chips.push(el('span', { class: 'fmp-chip fmp-chip-warn', text: t('Not paired yet') }))
		else if (d.online) chips.push(el('span', { class: 'fmp-chip fmp-chip-ok', text: t('Online, responds instantly') }))
		else if (d.instant) chips.push(el('span', { class: 'fmp-chip fmp-chip-warn', text: t('Offline since {when}', { when: ago(d.lastContact) }) }))
		else chips.push(el('span', { class: 'fmp-chip', text: t('Checks in every 15 min · last {when}', { when: ago(d.lastContact) }) }))
		if (d.battery !== null && d.battery !== undefined) {
			chips.push(el('span', { class: 'fmp-chip' + (d.battery <= 15 && !d.charging ? ' fmp-chip-warn' : ''), text: t('Battery {n}%', { n: d.battery }) + (d.charging ? ' ⚡' : '') }))
		}
		if (d.location) {
			chips.push(el('span', { class: 'fmp-chip', text: t('Location {when}', { when: ago(d.location.time) }) + (d.location.acc ? ' · ±' + Math.round(d.location.acc) + ' m' : '') }))
		} else {
			chips.push(el('span', { class: 'fmp-chip', text: t('No location yet') }))
		}
		if (d.tracking) chips.push(el('span', { class: 'fmp-chip fmp-chip-live', text: t('Live tracking') }))
		if (d.ringing) chips.push(el('span', { class: 'fmp-chip fmp-chip-ring', text: t('Ringing now') }))
		if (d.lostMode) chips.push(el('span', { class: 'fmp-chip fmp-chip-lost', text: t('Lost mode on') }))
		return chips
	}

	function panelContent(d) {
		const isOwner = d.role === 'owner'
		const frag = document.createDocumentFragment()

		frag.append(el('div', { class: 'fmp-panel-head' },
			el('div', {},
				el('h2', { text: d.name }),
				el('div', { class: 'fmp-muted', text: [d.role === 'helper' ? t('{name}\'s phone', { name: d.ownerName }) : null, d.model].filter(Boolean).join(' · ') }),
			),
			el('button', { type: 'button', class: 'fmp-btn fmp-btn-small', title: t('Center map on phone'), onclick: () => focusDevice(d, true), text: t('Center') }),
		))
		frag.append(el('div', { id: 'fmp-panel-status', class: 'fmp-chips' }, statusChips(d)))

		if (!d.paired && isOwner) {
			frag.append(el('div', { class: 'fmp-callout' },
				el('p', { text: t('This phone has not connected yet.') }),
				el('button', { type: 'button', class: 'fmp-btn', onclick: () => repair(d), text: t('Show pairing code again') }),
			))
		}

		// --- the big buttons
		const ring = d.ringing
			? el('button', { type: 'button', class: 'fmp-btn fmp-btn-big fmp-btn-stop', onclick: () => act(() => api('POST', 'api/devices/' + d.id + '/stop'), t('Stop sent')) }, '■ ', t('Stop ringing'))
			: el('button', { type: 'button', class: 'fmp-btn fmp-btn-big fmp-btn-panic', onclick: () => act(() => api('POST', 'api/devices/' + d.id + '/ring', { seconds: ringSeconds }), t('Ring sent to the phone')) }, '🔊 ', t('Ring loudly'))
		const durations = [[60, t('1 min')], [300, t('5 min')], [600, t('10 min')], [1800, t('30 min')]]
		const ringFor = el('select', { 'aria-label': t('Ring for'), onchange: e => { ringSeconds = Number(e.target.value) } },
			durations.map(([v, label]) => el('option', { value: v, selected: v === ringSeconds }, label)))
		const track = d.tracking
			? el('button', { type: 'button', class: 'fmp-btn fmp-btn-big', onclick: () => act(() => api('POST', 'api/devices/' + d.id + '/locate', { seconds: 0 }), t('Stopping live tracking')) }, t('Stop live tracking'))
			: el('button', { type: 'button', class: 'fmp-btn fmp-btn-big fmp-btn-primary', onclick: () => { fitted[d.id] = false; act(() => api('POST', 'api/devices/' + d.id + '/locate', { seconds: 600 }), t('Asking the phone for live location')) } }, '📍 ', t('Locate live'))
		frag.append(el('div', { class: 'fmp-actions' },
			el('div', { class: 'fmp-action' }, ring, d.ringing ? null : el('label', { class: 'fmp-inline' }, t('for'), ' ', ringFor)),
			el('div', { class: 'fmp-action' }, track, el('span', { class: 'fmp-muted fmp-small', text: d.tracking ? t('until {time}', { time: new Date(d.trackingUntil * 1000).toLocaleTimeString() }) : t('updates every few seconds for 10 min') })),
		))

		// --- lost mode
		const msg = el('textarea', {
			rows: 2, maxlength: 500, placeholder: t('Message on the lock screen, e.g. "This phone is lost. Please call 555-0100."'),
			oninput: e => { lostDraft = e.target.value },
		})
		msg.value = lostDraft !== null ? lostDraft : (d.lostMessage || '')
		frag.append(el('details', { class: 'fmp-section', open: d.lostMode || null },
			el('summary', {}, t('Lost mode'), d.lostMode ? el('span', { class: 'fmp-badge fmp-badge-lost', text: t('On') }) : null),
			el('p', { class: 'fmp-muted fmp-small', text: t('Shows your message full screen on the phone and keeps sending its location until you turn it off.') }),
			msg,
			el('div', { class: 'fmp-row' },
				el('button', { type: 'button', class: 'fmp-btn ' + (d.lostMode ? '' : 'fmp-btn-warn'), onclick: () => act(() => api('POST', 'api/devices/' + d.id + '/lost', { enabled: true, message: msg.value }), d.lostMode ? t('Message updated') : t('Lost mode turned on')).then(() => { lostDraft = null }) }, d.lostMode ? t('Update message') : t('Turn on lost mode')),
				d.lostMode ? el('button', { type: 'button', class: 'fmp-btn', onclick: () => act(() => api('POST', 'api/devices/' + d.id + '/lost', { enabled: false }), t('Lost mode turned off')).then(() => { lostDraft = null }) }, t('Turn off')) : null,
			),
		))

		// --- history
		const hours = [[1, t('1 hour')], [6, t('6 hours')], [24, t('24 hours')], [168, t('7 days')]]
		frag.append(el('div', { class: 'fmp-section fmp-row' },
			el('label', { class: 'fmp-inline' }, t('Trail on map:'), ' ',
				el('select', { onchange: e => { historyHours = Number(e.target.value); refresh() } },
					hours.map(([v, label]) => el('option', { value: v, selected: v === historyHours }, label)))),
			el('span', { class: 'fmp-muted fmp-small', text: t('{n} points', { n: trailPoints.length }) }),
		))

		// --- activity
		if (commands.length) {
			const names = { ring: t('Ring'), stop: t('Stop ringing'), track: t('Locate') }
			const states = { pending: t('waiting for phone'), delivered: t('received by phone'), done: t('done'), failed: t('failed'), expired: t('not delivered') }
			frag.append(el('details', { class: 'fmp-section' },
				el('summary', {}, t('Recent activity')),
				el('ul', { class: 'fmp-log' }, commands.slice(0, 8).map(c => el('li', {},
					el('span', { text: (c.type === 'track' && c.payload.seconds === 0 ? t('Stop live tracking') : names[c.type] || c.type) }),
					el('span', { class: 'fmp-muted', text: ' · ' + c.by + ' · ' + ago(c.created) + ' · ' }),
					el('span', { class: 'fmp-state fmp-state-' + c.status, text: states[c.status] || c.status }),
					c.result ? el('div', { class: 'fmp-muted fmp-small', text: c.result }) : null,
				))),
			))
		}

		// --- helpers (owner) / leave (helper)
		if (isOwner) {
			frag.append(helpersSection(d))
			frag.append(el('details', { class: 'fmp-section' },
				el('summary', {}, t('Phone settings')),
				el('div', { class: 'fmp-row' },
					el('button', { type: 'button', class: 'fmp-btn', onclick: () => rename(d) }, t('Rename')),
					el('button', { type: 'button', class: 'fmp-btn', onclick: () => repair(d) }, t('Pair again')),
					el('button', { type: 'button', class: 'fmp-btn fmp-btn-danger', onclick: () => remove(d) }, t('Remove phone')),
				),
				el('p', { class: 'fmp-muted fmp-small', text: [d.appVersion ? t('App version {v}', { v: d.appVersion }) : null, t('Pairing again makes the old pairing stop working.')].filter(Boolean).join(' · ') }),
			))
		} else {
			frag.append(el('div', { class: 'fmp-section' },
				el('button', { type: 'button', class: 'fmp-btn fmp-btn-small', onclick: () => confirmDo(t('Stop helping to find {name}?', { name: d.name }), () => act(() => api('DELETE', 'api/devices/' + d.id + '/helpers/' + encodeURIComponent(ME)), t('Removed'))) }, t('Stop helping with this phone')),
			))
		}
		return frag
	}

	function helpersSection(d) {
		const results = el('ul', { class: 'fmp-suggest', role: 'listbox' })
		let timer = null
		const input = el('input', {
			type: 'search', placeholder: t('Add a person by name…'), 'aria-label': t('Add a person by name'), autocomplete: 'off',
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
							}, u.name, el('span', { class: 'fmp-muted', text: ' ' + u.uid })),
						)))
						if (!results.children.length) results.append(el('li', { class: 'fmp-muted fmp-small', text: t('Nobody found') }))
					} catch (err) { toast(err.message, true) }
				}, 250)
			},
		})
		return el('details', { class: 'fmp-section', open: d.helpers.length ? true : null },
			el('summary', {}, t('People who can help'), el('span', { class: 'fmp-muted', text: ' (' + d.helpers.length + ')' })),
			el('p', { class: 'fmp-muted fmp-small', text: t('They can see where this phone is, make it ring and turn on lost mode. You get a notification when they do.') }),
			el('ul', { class: 'fmp-helpers' }, d.helpers.map(h => el('li', {},
				el('span', { text: h.name }),
				el('button', { type: 'button', class: 'fmp-btn fmp-btn-small', 'aria-label': t('Remove {name}', { name: h.name }), onclick: () => act(() => api('DELETE', 'api/devices/' + d.id + '/helpers/' + encodeURIComponent(h.uid)), t('Removed')) }, t('Remove')),
			))),
			el('div', { class: 'fmp-search' }, input, results),
		)
	}

	// ------------------------------------------------------------- dialogs

	const dialog = document.getElementById('fmp-dialog')

	function openDialog(...content) {
		dialog.replaceChildren(el('div', { class: 'fmp-dialog-body' }, ...content))
		if (!dialog.open) dialog.showModal()
	}
	const closeDialog = () => dialog.close()

	function confirmDo(question, fn) {
		openDialog(
			el('p', { text: question }),
			el('div', { class: 'fmp-row fmp-row-end' },
				el('button', { type: 'button', class: 'fmp-btn', onclick: closeDialog }, t('Cancel')),
				el('button', { type: 'button', class: 'fmp-btn fmp-btn-danger', onclick: () => { closeDialog(); fn() } }, t('Yes')),
			),
		)
	}

	function qr(text) {
		const q = qrcode(0, 'M')
		q.addData(text)
		q.make()
		const box = el('div', { class: 'fmp-qr', role: 'img', 'aria-label': t('QR code') })
		box.innerHTML = q.createSvgTag({ cellSize: 4, margin: 3, scalable: true })
		return box
	}

	function showPairing(d, pairing) {
		openDialog(
			el('h2', { text: t('Set up {name}', { name: d.name }) }),
			el('div', { class: 'fmp-steps' },
				el('div', { class: 'fmp-step' },
					el('h3', { text: t('1. Install the app on the phone') }),
					qr(APK_URL),
					el('p', { class: 'fmp-small' }, t('Scan with the phone camera, or open'), ' ', el('a', { href: APK_URL, text: t('this link') }), ' ', t('on the phone. Allow installing from the browser when Android asks.')),
				),
				el('div', { class: 'fmp-step' },
					el('h3', { text: t('2. Pair it') }),
					qr(pairing.link),
					el('p', { class: 'fmp-small' }, t('Scan this with the phone camera and open it with Find My Droid. On the phone itself, tap:'), ' ', el('a', { href: pairing.link, text: t('pair this phone') }), '.'),
				),
			),
			el('p', { class: 'fmp-small fmp-muted', text: t('The pairing code is shown only now and expires after 1 hour. Don\'t share it: until the phone uses it, anyone who has it could pair in its place. If it expires, use "Pair again".') }),
			el('details', { class: 'fmp-small' }, el('summary', {}, t('Can\'t scan? Copy the pairing link')),
				el('input', { type: 'text', readonly: true, value: pairing.link, class: 'fmp-copy', onfocus: e => e.target.select() })),
			el('div', { class: 'fmp-row fmp-row-end' }, el('button', { type: 'button', class: 'fmp-btn fmp-btn-primary', onclick: () => { closeDialog(); refresh() } }, t('Done'))),
		)
	}

	function addPhone() {
		const name = el('input', { type: 'text', maxlength: 128, placeholder: t('e.g. My Pixel'), required: true })
		const form = el('form', {
			onsubmit: async e => {
				e.preventDefault()
				try {
					const r = await api('POST', 'api/devices', { name: name.value })
					selectedId = r.device.id
					showPairing(r.device, r.pairing)
					refresh()
				} catch (err) { toast(err.message, true) }
			},
		},
		el('h2', { text: t('Add a phone') }),
		el('label', { class: 'fmp-label' }, t('Name'), name),
		el('div', { class: 'fmp-row fmp-row-end' },
			el('button', { type: 'button', class: 'fmp-btn', onclick: closeDialog }, t('Cancel')),
			el('button', { type: 'submit', class: 'fmp-btn fmp-btn-primary' }, t('Next')),
		))
		openDialog(form)
		name.focus()
	}

	function repair(d) {
		confirmDo(t('Make a new pairing code for {name}? The phone stops working with the old one until you pair it again.', { name: d.name }), async () => {
			try {
				const r = await api('POST', 'api/devices/' + d.id + '/pair')
				showPairing(d, r.pairing)
				refresh()
			} catch (e) { toast(e.message, true) }
		})
	}

	function rename(d) {
		const name = el('input', { type: 'text', maxlength: 128, value: d.name, required: true })
		openDialog(el('form', {
			onsubmit: e => { e.preventDefault(); closeDialog(); act(() => api('PUT', 'api/devices/' + d.id, { name: name.value }), t('Renamed')) },
		},
		el('h2', { text: t('Rename phone') }),
		el('label', { class: 'fmp-label' }, t('Name'), name),
		el('div', { class: 'fmp-row fmp-row-end' },
			el('button', { type: 'button', class: 'fmp-btn', onclick: closeDialog }, t('Cancel')),
			el('button', { type: 'submit', class: 'fmp-btn fmp-btn-primary' }, t('Save')),
		)))
		name.select()
	}

	function remove(d) {
		confirmDo(t('Remove {name}? Its location history is deleted and the phone app stops working until paired again.', { name: d.name }), () => {
			selectedId = null
			act(() => api('DELETE', 'api/devices/' + d.id), t('Phone removed'))
		})
	}

	document.getElementById('fmp-add').addEventListener('click', addPhone)
	dialog.addEventListener('click', e => { if (e.target === dialog) closeDialog() })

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
