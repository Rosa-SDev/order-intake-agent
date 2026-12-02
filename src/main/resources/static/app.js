// The owner's approval page (ADR-0008).
//
// Everything a customer or the model wrote is untrusted. It reaches the page only through
// textContent, never as HTML: nothing here hands a string to the HTML parser, and ApprovalPageTest
// fails if anything starts to.

const KEY_STORAGE = 'order-intake.api-key';
const ZONE = 'America/Bogota';

const money = new Intl.NumberFormat('es-CO', { style: 'currency', currency: 'COP', maximumFractionDigits: 0 });
const when = new Intl.DateTimeFormat('en-GB', {
	timeZone: ZONE, weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit',
});

const REVIEW_REASONS = {
	NOT_AN_ORDER: 'Not an order',
	NOT_UNDERSTOOD: 'The model could not read it',
	MODEL_UNAVAILABLE: 'No model answered',
	AGENT_DID_NOT_ACT: 'The agent did nothing with it',
	AGENT_HANDED_OVER: 'The agent handed it to you',
	READINGS_DISAGREE: 'Two readings of the order differ',
	NOT_AVAILABLE: 'Not enough stock',
	STILL_INCOMPLETE: 'Still incomplete after two questions',
	HANDLING_FAILED: 'Handling failed three times',
};

const STATUSES = {
	RECEIVED: 'Received, not handled',
	DRAFTED: 'Drafted',
	AWAITING_CUSTOMER: 'Waiting for the customer',
	ANSWERED: 'Answered',
	NEEDS_OWNER: 'Needs you',
};

const $ = (id) => document.getElementById(id);

/** Builds an element. Text goes in as textContent, so markup in it stays text. */
function el(tag, { className, text, attrs } = {}, ...children) {
	const node = document.createElement(tag);
	if (className) node.className = className;
	if (text !== undefined && text !== null) node.textContent = String(text);
	for (const [name, value] of Object.entries(attrs ?? {})) node.setAttribute(name, value);
	node.append(...children.filter(Boolean));
	return node;
}

class ApiError extends Error {
	constructor(status, detail) {
		super(detail);
		this.status = status;
	}
}

function storedKey() {
	return sessionStorage.getItem(KEY_STORAGE);
}

/** Same origin only, the key in a header and never in the URL. */
async function api(method, path) {
	const response = await fetch(path, {
		method,
		headers: { 'X-API-Key': storedKey() ?? '', Accept: 'application/json' },
		cache: 'no-store',
		credentials: 'omit',
		redirect: 'error',
	});
	if (!response.ok) {
		let detail = `${response.status} ${response.statusText}`;
		try {
			const problem = await response.json();
			if (problem && problem.detail) detail = problem.detail;
		} catch {
			// Not a problem detail; the status says enough.
		}
		throw new ApiError(response.status, detail);
	}
	return response.json();
}

function notify(text, kind = 'info') {
	const notice = $('notice');
	notice.textContent = text;
	notice.dataset.kind = kind;
	notice.hidden = !text;
}

function showLocked() {
	$('unlock').hidden = false;
	$('queues').hidden = true;
	$('session-actions').hidden = true;
	$('api-key').focus();
}

function showUnlocked() {
	$('unlock').hidden = true;
	$('queues').hidden = false;
	$('session-actions').hidden = false;
}

function forgetKey(reason) {
	sessionStorage.removeItem(KEY_STORAGE);
	$('approvals').replaceChildren();
	$('inbox').replaceChildren();
	notify(reason ?? '', reason ? 'error' : 'info');
	showLocked();
}

function onFailure(error) {
	if (error instanceof ApiError && error.status === 401) {
		forgetKey('That key was not accepted. Type it again.');
		return;
	}
	notify(error instanceof ApiError ? error.message : 'The application did not answer. Is it running?', 'error');
}

// ---- Rendering ----

function fact(label, value) {
	if (value === undefined || value === null || value === '') return null;
	return el('div', { className: 'fact' }, el('dt', { text: label }), el('dd', { text: value }));
}

function customerWords(text, clarifications, receivedAt) {
	const bubble = el('figure', { className: 'bubble' },
		el('figcaption', { className: 'bubble__caption', text: `Customer wrote · ${when.format(new Date(receivedAt))}` }),
		el('blockquote', { className: 'bubble__text', text }));
	if (clarifications) {
		bubble.append(el('p', { className: 'bubble__label', text: 'Then answered' }),
			el('blockquote', { className: 'bubble__text bubble__text--reply', text: clarifications }));
	}
	return bubble;
}

function actionButton(label, className, onClick) {
	const button = el('button', { className: `button ${className}`, text: label, attrs: { type: 'button' } });
	button.addEventListener('click', onClick);
	return button;
}

/** Disables the card's buttons while the request runs, so a double click is one request. */
async function act(card, request, done) {
	const buttons = card.querySelectorAll('button');
	buttons.forEach((button) => { button.disabled = true; });
	try {
		await request();
		notify(done, 'success');
		await load();
	} catch (error) {
		buttons.forEach((button) => { button.disabled = false; });
		onFailure(error);
	}
}

function approvalCard(draft, flavors) {
	const card = el('li', { className: 'card' });
	const flavor = flavors.get(draft.batchId) ?? `Batch ${draft.batchId}`;
	const handover = draft.fulfillment === 'DELIVERY' ? 'Delivery' : draft.fulfillment === 'PICKUP' ? 'Pickup' : null;

	const words = draft.originalMessage
		? customerWords(draft.originalMessage.text, draft.originalMessage.clarifications, draft.originalMessage.receivedAt)
		: el('p', { className: 'bubble bubble--none', text: 'Drafted by hand: there is no message from the customer.' });

	const ticket = el('div', { className: 'ticket' },
		el('p', { className: 'ticket__who', text: draft.customerAlias }),
		el('p', { className: 'ticket__what', text: `${draft.quantity} × ${flavor}` }),
		el('dl', { className: 'facts' },
			fact('Unit price', money.format(draft.unitPrice)),
			fact('Total', money.format(draft.total)),
			fact('Handover', handover ?? 'Not arranged yet'),
			fact('Where', draft.location),
			fact('When', draft.timeWindow),
			fact('Payment', draft.paymentStatus === 'PAID' ? `Paid (${draft.paymentMethod ?? 'method not set'})` : 'Not paid')));

	if (draft.originalMessage?.creditRequested) {
		ticket.append(el('p', { className: 'flag', text: 'Asked to pay later. Credit is never granted by the agent: decide it yourself.' }));
	}

	const actions = el('div', { className: 'card__actions' },
		actionButton('Confirm', 'button--primary', () => act(card,
			() => api('POST', `/api/reservations/${encodeURIComponent(draft.reservationId)}/confirm`),
			`Confirmed: ${draft.quantity} × ${flavor} for ${draft.customerAlias}.`)),
		actionButton('Reject', 'button--danger', () => {
			if (!window.confirm(`Reject the draft of ${draft.customerAlias}? Its units go back on sale.`)) return;
			act(card, () => api('POST', `/api/reservations/${encodeURIComponent(draft.reservationId)}/reject`),
				`Rejected the draft of ${draft.customerAlias}.`);
		}));

	card.append(el('div', { className: 'card__body' }, words, ticket), actions);
	return card;
}

function inboxCard(message) {
	const card = el('li', { className: 'card card--inbox' });
	const reason = REVIEW_REASONS[message.reviewReason] ?? STATUSES[message.status] ?? message.status;

	const notes = el('div', { className: 'ticket' },
		el('p', { className: 'ticket__who', text: message.customerAlias }),
		el('p', { className: 'tag', text: reason }),
		el('dl', { className: 'facts' },
			fact('Status', STATUSES[message.status] ?? message.status),
			fact('Read as', message.intent)));
	if (message.creditRequested) {
		notes.append(el('p', { className: 'flag', text: 'Asked to pay later.' }));
	}
	if (message.suggestedReply) {
		notes.append(el('p', { className: 'bubble__label', text: 'Suggested reply, not sent' }),
			el('blockquote', { className: 'suggested', text: message.suggestedReply }));
	}

	const actions = el('div', { className: 'card__actions' });
	// Only a message no model answered is worth another try; the rest were read and judged.
	if (message.status === 'NEEDS_OWNER' && message.reviewReason === 'MODEL_UNAVAILABLE') {
		actions.append(actionButton('Try again', 'button--primary', () => act(card,
			() => api('POST', `/api/messages/${encodeURIComponent(message.id)}/retry`),
			`Tried the message of ${message.customerAlias} again.`)));
	}
	actions.append(actionButton('Resolve', 'button--quiet', () => act(card,
		() => api('POST', `/api/messages/${encodeURIComponent(message.id)}/resolve`),
		`Resolved the message of ${message.customerAlias}.`)));

	card.append(el('div', { className: 'card__body' },
		customerWords(message.text, message.clarifications, message.receivedAt), notes), actions);
	return card;
}

function fill(listId, items, render) {
	$(listId).replaceChildren(...items.map(render));
	$(`${listId}-empty`).hidden = items.length > 0;
	$(`${listId}-count`).textContent = items.length ? String(items.length) : '';
}

async function load() {
	const [approvals, open, batches] = await Promise.all([
		api('GET', '/api/approvals'),
		api('GET', '/api/messages?open=true'),
		api('GET', '/api/batches'),
	]);
	const flavors = new Map(batches.map((batch) => [batch.id, batch.productName]));
	// A drafted message is already on the left, next to its draft.
	const inbox = open.filter((message) => message.status !== 'DRAFTED');
	fill('approvals', approvals, (draft) => approvalCard(draft, flavors));
	fill('inbox', inbox, inboxCard);
	showUnlocked();
}

async function refresh() {
	try {
		await load();
	} catch (error) {
		onFailure(error);
	}
}

$('unlock').addEventListener('submit', async (event) => {
	event.preventDefault();
	const input = $('api-key');
	sessionStorage.setItem(KEY_STORAGE, input.value.trim());
	input.value = '';
	notify('');
	await refresh();
});
$('refresh').addEventListener('click', () => { notify(''); refresh(); });
$('forget-key').addEventListener('click', () => forgetKey());

if (storedKey()) refresh(); else showLocked();
