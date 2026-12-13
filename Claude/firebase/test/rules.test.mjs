// Firestore rules tests for the duplicate-pairing merge (run by the firestore-rules job of claude-release.yml):
//   npm ci && npm test        (starts the Firestore emulator; needs Java)
import { initializeTestEnvironment, assertSucceeds, assertFails } from '@firebase/rules-unit-testing';
import { doc, setDoc, getDoc, deleteDoc, writeBatch, Timestamp, serverTimestamp } from 'firebase/firestore';
import { readFileSync } from 'fs';

const env = await initializeTestEnvironment({ projectId: 'demo-kavach', firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') } });
let pass = 0, fail = 0;
async function t(name, p) { try { await p; pass++; console.log('ok  ', name); } catch (e) { fail++; console.log('FAIL', name, e.message.split('\n')[0]); } }

async function seed(extraOld = {}, extraNew = {}) {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (c) => {
    const db = c.firestore();
    await setDoc(doc(db, 'devices/old'), { ownerUid: 'parent', deviceUid: 'kidOld', hwId: 'HW1', name: 'X', ...extraOld });
    await setDoc(doc(db, 'devices/new'), { ownerUid: 'parent', deviceUid: 'kidNew', hwId: 'HW1', name: 'X', ...extraNew });
    await setDoc(doc(db, 'devices/other'), { ownerUid: 'parent', deviceUid: 'kidOther', hwId: 'HW2', name: 'Y', mergedInto: 'new' });
    await setDoc(doc(db, 'devices/old/sms/s1'), { address: '+91', body: 'hi', type: 'in', ts: Timestamp.fromMillis(1000) });
    await setDoc(doc(db, 'devices/other/sms/s9'), { address: '+91', body: 'x', type: 'in', ts: Timestamp.fromMillis(1000) });
  });
}
const parent = () => env.authenticatedContext('parent').firestore();
const sms = { address: '+91', body: 'hi', type: 'in', ts: Timestamp.fromMillis(1000) };

await seed();
await t('parent can mark the old record mergedInto', assertSucceeds(setDoc(doc(parent(), 'devices/old'), { mergedInto: 'new' }, { merge: true })));
await t('exact copy allowed once marked', assertSucceeds(setDoc(doc(parent(), 'devices/new/sms/s1'), { ...sms, mergedFrom: 'old' })));

await seed();
await t('copy refused before the old record is marked', assertFails(setDoc(doc(parent(), 'devices/new/sms/s1'), { ...sms, mergedFrom: 'old' })));

await seed({ mergedInto: 'new' });
await t('forged body refused', assertFails(setDoc(doc(parent(), 'devices/new/sms/s1'), { ...sms, body: 'FAKE', mergedFrom: 'old' })));
await t('invented id (no source doc) refused', assertFails(setDoc(doc(parent(), 'devices/new/sms/zz'), { ...sms, mergedFrom: 'old' })));
await t('extra field refused', assertFails(setDoc(doc(parent(), 'devices/new/sms/s1'), { ...sms, extra: 1, mergedFrom: 'old' })));
await t('different hwId refused', assertFails(setDoc(doc(parent(), 'devices/new/sms/s9'), { address: '+91', body: 'x', type: 'in', ts: Timestamp.fromMillis(1000), mergedFrom: 'other' })));
await t('batch of 6 copies within lookup limit', (async () => {
  await env.withSecurityRulesDisabled(async (c) => { for (let i = 0; i < 6; i++) await setDoc(doc(c.firestore(), `devices/old/sms/b${i}`), { ...sms, body: 'b' + i }); });
  const db = parent();
  const b = writeBatch(db);
  for (let i = 0; i < 6; i++) b.set(doc(db, `devices/new/sms/b${i}`), { ...sms, body: 'b' + i, mergedFrom: 'old' });
  await assertSucceeds(b.commit());
})());
await t('parent deletes old telemetry and record', (async () => {
  await assertSucceeds(deleteDoc(doc(parent(), 'devices/old/sms/s1')));
  await assertSucceeds(deleteDoc(doc(parent(), 'devices/old')));
})());
await t('deleted record reads as denied (handled as gone by the apps)', assertFails(getDoc(doc(parent(), 'devices/old'))));
await t('child still writes its own sms', assertSucceeds(setDoc(doc(env.authenticatedContext('kidNew').firestore(), 'devices/new/sms/k1'), sms)));
await t('other parent cannot copy', assertFails(setDoc(doc(env.authenticatedContext('stranger').firestore(), 'devices/new/sms/b0'), { ...sms, body: 'b0', mergedFrom: 'old' })));

// --- server-owned pairedAt, fixed hwId ---
await env.clearFirestore();
const kid = env.authenticatedContext('kidX').firestore();
await t('child creates its record without pairedAt', assertSucceeds(setDoc(doc(kid, 'devices/x'), { deviceUid: 'kidX', name: 'X', hwId: 'HWX' })));
await t('child cannot create a record with its own pairedAt', assertFails(setDoc(doc(env.authenticatedContext('kidY').firestore(), 'devices/y'), { deviceUid: 'kidY', pairedAt: Timestamp.fromMillis(9e12) })));
await t('unpaired child may update its token and battery', assertSucceeds(setDoc(doc(kid, 'devices/x'), { fcmToken: 'tok', battery: 80 }, { merge: true })));
await t('unpaired child cannot set pairedAt without an owner', assertFails(setDoc(doc(kid, 'devices/x'), { pairedAt: serverTimestamp() }, { merge: true })));
await t('pairing with a client-chosen pairedAt is refused', assertFails(setDoc(doc(kid, 'devices/x'), { ownerUid: 'parent', pairedAt: Timestamp.fromMillis(9e12) }, { merge: true })));
await t('pairing with the server time is allowed', assertSucceeds(setDoc(doc(kid, 'devices/x'), { ownerUid: 'parent', pairedAt: serverTimestamp() }, { merge: true })));
await t('child cannot move pairedAt later', assertFails(setDoc(doc(kid, 'devices/x'), { pairedAt: Timestamp.fromMillis(9e12) }, { merge: true })));
await t('child cannot change its hwId once set', assertFails(setDoc(doc(kid, 'devices/x'), { hwId: 'OTHER' }, { merge: true })));
await t('child still updates battery / lastSeen', assertSucceeds(setDoc(doc(kid, 'devices/x'), { battery: { level: 50 }, lastSeen: serverTimestamp() }, { merge: true })));

// --- remove a phone, rename, Locate answers ---
await env.clearFirestore();
await env.withSecurityRulesDisabled(async (c) => {
  const db = c.firestore();
  await setDoc(doc(db, 'devices/r'), { ownerUid: 'parent', deviceUid: 'kidR', hwId: 'HWR', name: 'Pixel' });
  for (let i = 0; i < 100; i++) await setDoc(doc(db, `devices/r/sms/m${i}`), { ...sms, body: 'm' + i });
  await setDoc(doc(db, 'devices/r/commands/c1'), { type: 'locate', status: 'pending' });
});
const kidR = env.authenticatedContext('kidR').firestore();
await t('child answers a Locate request with a reason', assertSucceeds(setDoc(doc(kidR, 'devices/r/commands/c1'), { status: 'failed', reason: 'location_off', answeredAt: serverTimestamp() }, { merge: true })));
await t('child cannot delete a Locate request', assertFails(deleteDoc(doc(kidR, 'devices/r/commands/c1'))));
await t('parent renames the phone (alias)', assertSucceeds(setDoc(doc(parent(), 'devices/r'), { alias: 'Riya' }, { merge: true })));
await t('stranger cannot rename', assertFails(setDoc(doc(env.authenticatedContext('stranger').firestore(), 'devices/r'), { alias: 'X' }, { merge: true })));
await t('parent deletes 100 records in one batch', (async () => {
  const db = parent();
  const b = writeBatch(db);
  for (let i = 0; i < 100; i++) b.delete(doc(db, `devices/r/sms/m${i}`));
  await assertSucceeds(b.commit());
})());
await t('parent deletes Locate requests and the record', (async () => {
  await assertSucceeds(deleteDoc(doc(parent(), 'devices/r/commands/c1')));
  await assertSucceeds(deleteDoc(doc(parent(), 'devices/r')));
})());
await t('removed child can register again, unpaired', assertSucceeds(setDoc(doc(kidR, 'devices/r'), { deviceUid: 'kidR', hwId: 'HWR', name: 'Pixel' }, { merge: true })));
await t('an unpaired child may still write (no parent can read it)', assertSucceeds(setDoc(doc(kidR, 'devices/r/sms/z'), sms)));

console.log(`\n${pass} passed, ${fail} failed`);
await env.cleanup();
process.exit(fail ? 1 : 0);
