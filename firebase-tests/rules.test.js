import { after, before, beforeEach, test } from 'node:test';
import { readFileSync } from 'node:fs';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { get, orderByChild, query, ref, serverTimestamp, set, startAt, update } from 'firebase/database';

const PAIR = 'paar-0000-0000-0000-0001';
const ENTRY = 'eintrag-0000-0000-0000-0001';
const CODE = 'a'.repeat(32);
const CODE2 = 'b'.repeat(32);
const DAY = 24 * 60 * 60 * 1000;

let env, anna, ben, carl, guest;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-lovetagebuch',
    database: { rules: readFileSync(new URL('../database.rules.json', import.meta.url), 'utf8') },
  });
  anna = env.authenticatedContext('anna').database();
  ben = env.authenticatedContext('ben').database();
  carl = env.authenticatedContext('carl').database();
  guest = env.unauthenticatedContext().database();
});
beforeEach(() => env.clearDatabase());
after(() => env.cleanup());

const admin = (fn) => env.withSecurityRulesDisabled((c) => fn(c.database()));
const invite = (db, uid, { pair = PAIR, code = CODE, old } = {}) => update(ref(db), {
  [`couples/${pair}/members/a/uid`]: uid,
  [`couples/${pair}/members/a/name`]: uid,
  [`users/${uid}/coupleId`]: pair,
  ...(old ? { [`inviteCodes/${old}`]: null } : {}),
  [`inviteCodes/${code}`]: { coupleId: pair, creator: uid, creatorName: uid, createdAt: serverTimestamp() },
});
const join = (db, uid, { pair = PAIR, code = CODE } = {}) => update(ref(db), {
  [`couples/${pair}/members/b`]: { uid, name: uid, code },
  [`inviteCodes/${code}`]: null,
  [`users/${uid}/coupleId`]: pair,
});
const connect = async () => { await invite(anna, 'anna'); await join(ben, 'ben'); };
const entry = (author, extra = {}) => ({
  author, text: 'Hallo', createdAt: 1, updatedAt: serverTimestamp(), deleted: false, ...extra,
});
const entryRef = (db, id = ENTRY) => ref(db, `couples/${PAIR}/entries/${id}`);
const end = (db, uid) => set(ref(db, `couples/${PAIR}/ended`), { by: uid, at: serverTimestamp() });

test('ohne Anmeldung ist alles gesperrt', async () => {
  await connect();
  for (const path of ['/', 'couples', `couples/${PAIR}`, 'inviteCodes', `inviteCodes/${CODE}`, 'users/anna']) {
    await assertFails(get(ref(guest, path)));
  }
  await assertFails(set(ref(guest, `couples/${PAIR}/entries/${ENTRY}`), entry('anna')));
});

test('einladen und annehmen', async () => {
  await assertSucceeds(invite(anna, 'anna'));
  await assertSucceeds(get(ref(ben, `inviteCodes/${CODE}`)));
  await assertSucceeds(join(ben, 'ben'));
  await assertSucceeds(get(ref(anna, `couples/${PAIR}/members`)));
  await assertSucceeds(get(ref(ben, `couples/${PAIR}/members`)));
});

test('Codes und Paare lassen sich nicht auflisten', async () => {
  await connect();
  for (const db of [anna, carl]) {
    await assertFails(get(ref(db, 'inviteCodes')));
    await assertFails(get(ref(db, 'couples')));
    await assertFails(get(ref(db, 'users')));
  }
});

test('ein Dritter sieht und schreibt nichts', async () => {
  await connect();
  await set(entryRef(anna), entry('anna'));
  for (const path of ['', '/members', '/entries', `/entries/${ENTRY}`, '/thoughts', '/ended']) {
    await assertFails(get(ref(carl, `couples/${PAIR}${path}`)));
  }
  await assertFails(set(entryRef(carl, 'eintrag-0000-0000-0000-0002'), entry('carl')));
  await assertFails(set(entryRef(carl), entry('carl')));
  await assertFails(set(entryRef(carl), null));
  await assertFails(end(carl, 'carl'));
  await assertFails(set(ref(carl, `couples/${PAIR}`), null));
  await assertFails(set(ref(carl, `couples/${PAIR}/members/a`), { uid: 'carl', name: 'carl' }));
  await assertFails(get(ref(carl, 'users/anna')));
  await assertFails(set(ref(carl, 'users/anna/coupleId'), PAIR));
});

test('ein Code gilt nur einmal', async () => {
  await connect();
  await assertFails(join(carl, 'carl'));
  await admin((db) => set(ref(db, `inviteCodes/${CODE}`), { coupleId: PAIR, creator: 'anna', creatorName: 'anna', createdAt: Date.now() }));
  await assertFails(join(carl, 'carl'));
});

test('der Code muss beim Beitritt verbraucht werden', async () => {
  await invite(anna, 'anna');
  await assertFails(set(ref(ben, `couples/${PAIR}/members/b`), { uid: 'ben', name: 'ben', code: CODE }));
});

test('ohne oder mit falschem Code kein Beitritt', async () => {
  await invite(anna, 'anna');
  await invite(carl, 'carl', { pair: 'paar-0000-0000-0000-0009', code: CODE2 });
  await assertFails(set(ref(ben, `couples/${PAIR}/members/b`), { uid: 'ben', name: 'ben' }));
  await assertFails(join(ben, 'ben', { code: 'c'.repeat(32) }));
  await assertFails(join(ben, 'ben', { code: CODE2 }));
});

test('abgelaufener Code wird abgelehnt', async () => {
  await invite(anna, 'anna');
  await admin((db) => set(ref(db, `inviteCodes/${CODE}/createdAt`), Date.now() - DAY - 1000));
  await assertFails(join(ben, 'ben'));
});

test('die eigene Einladung lässt sich nicht annehmen', async () => {
  await invite(anna, 'anna');
  await assertFails(join(anna, 'anna'));
});

test('neue Einladung ersetzt die alte', async () => {
  await invite(anna, 'anna');
  await assertSucceeds(invite(anna, 'anna', { code: CODE2, old: CODE }));
  await assertFails(join(ben, 'ben', { code: CODE }));
  await assertSucceeds(join(ben, 'ben', { code: CODE2 }));
});

test('keine Einladung für fremde oder volle Paare, kein gefälschtes Datum', async () => {
  await connect();
  const forged = { coupleId: PAIR, creator: 'carl', creatorName: 'x', createdAt: serverTimestamp() };
  await assertFails(set(ref(carl, `inviteCodes/${CODE2}`), forged));
  await assertFails(set(ref(anna, `inviteCodes/${CODE2}`), { ...forged, creator: 'anna' }));
  await assertFails(set(ref(carl, `inviteCodes/${CODE2}`), { ...forged, creator: 'anna' }));
  await env.clearDatabase();
  await assertFails(update(ref(anna), {
    [`couples/${PAIR}/members/a`]: { uid: 'anna', name: 'anna' },
    [`inviteCodes/${CODE}`]: { coupleId: PAIR, creator: 'anna', creatorName: 'anna', createdAt: Date.now() + DAY * 300 },
  }));
});

test('fremde Einladungen kann niemand löschen', async () => {
  await invite(anna, 'anna');
  await assertFails(set(ref(carl, `inviteCodes/${CODE}`), null));
  await assertSucceeds(update(ref(anna), { [`inviteCodes/${CODE}`]: null, [`couples/${PAIR}`]: null, 'users/anna/coupleId': null }));
});

test('Einträge: beide lesen, nur der Verfasser ändert', async () => {
  await connect();
  await assertSucceeds(set(entryRef(anna), entry('anna')));
  await assertSucceeds(get(query(ref(ben, `couples/${PAIR}/entries`), orderByChild('updatedAt'), startAt(0))));
  await assertFails(set(entryRef(ben), entry('ben', { text: 'überschrieben' })));
  await assertFails(set(entryRef(ben), entry('anna', { text: 'gefälscht' })));
  await assertFails(set(entryRef(ben), null));
  await assertFails(set(entryRef(ben, 'eintrag-0000-0000-0000-0003'), entry('anna')));
  await assertSucceeds(set(entryRef(anna), entry('anna', { text: 'geändert' })));
  await assertSucceeds(set(entryRef(anna), entry('anna', { text: '', deleted: true })));
});

test('ungültige Einträge werden abgelehnt', async () => {
  await connect();
  for (const bad of [
    { text: '' }, { text: 'x'.repeat(20001) }, { text: 5 }, { updatedAt: 5 }, { createdAt: 'x' },
    { deleted: 'ja' }, { fremd: true }, { deleted: null },
  ]) await assertFails(set(entryRef(anna), entry('anna', bad)));
  await assertFails(set(ref(anna, `couples/${PAIR}/anderes`), true));
  await assertSucceeds(set(entryRef(anna), entry('anna', { text: 'x'.repeat(20000) })));
});

test('Gedanken: nur im eigenen Namen und mit Serverzeit', async () => {
  await connect();
  const thought = (db, value) => set(ref(db, `couples/${PAIR}/thoughts/gedanke-0000-0000-0000-0001`), value);
  await assertFails(thought(anna, { author: 'ben', at: serverTimestamp() }));
  await assertFails(thought(anna, { author: 'anna', at: 5 }));
  await assertFails(thought(carl, { author: 'carl', at: serverTimestamp() }));
  await assertSucceeds(thought(anna, { author: 'anna', at: serverTimestamp() }));
  await assertSucceeds(thought(anna, { author: 'anna', at: serverTimestamp() }));
  await assertFails(thought(ben, { author: 'ben', at: serverTimestamp() }));
});

test('beenden: lesen geht noch, schreiben nicht, aufräumen erst der Letzte', async () => {
  await connect();
  await set(entryRef(anna), entry('anna'));
  await assertSucceeds(end(ben, 'ben'));
  await assertFails(end(anna, 'anna'));
  await assertFails(set(ref(ben, `couples/${PAIR}/ended`), null));
  await assertSucceeds(get(ref(anna, `couples/${PAIR}/entries`)));
  await assertFails(set(entryRef(anna, 'eintrag-0000-0000-0000-0004'), entry('anna')));
  await assertFails(set(ref(ben, `couples/${PAIR}`), null));
  await assertSucceeds(set(ref(ben, `couples/${PAIR}/members/b/left`), true));
  await assertFails(set(ref(ben, `couples/${PAIR}`), null));
  await assertSucceeds(set(ref(anna, `couples/${PAIR}/members/a/left`), true));
  await assertSucceeds(set(ref(anna, `couples/${PAIR}`), null));
});

test('eigene Inhalte lassen sich auch nach dem Ende entfernen', async () => {
  await connect();
  await set(entryRef(anna), entry('anna'));
  await end(ben, 'ben');
  await assertFails(set(entryRef(ben), null));
  await assertSucceeds(set(entryRef(anna), null));
});

test('ein verbundenes Paar kann niemand einfach löschen', async () => {
  await connect();
  await assertFails(set(ref(anna, `couples/${PAIR}`), null));
  await assertFails(set(ref(ben, `couples/${PAIR}`), null));
  await assertFails(set(ref(anna, `couples/${PAIR}/members/b`), null));
  await assertFails(set(ref(anna, `couples/${PAIR}/members/b/name`), 'x'));
  await assertSucceeds(set(ref(anna, `couples/${PAIR}/members/a/name`), 'Anna'));
});

test('Löschen lässt sich gefahrlos wiederholen', async () => {
  const withdraw = () => update(ref(anna), {
    [`inviteCodes/${CODE}`]: null, [`couples/${PAIR}`]: null, 'users/anna/coupleId': null,
  });
  await invite(anna, 'anna');
  await assertSucceeds(withdraw());
  await assertSucceeds(withdraw());
  await connect();
  await assertFails(withdraw());
  await assertFails(set(ref(carl, `couples/${PAIR}`), null));
});
