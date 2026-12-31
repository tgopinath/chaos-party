// Firestore rules in gopinath-apps are shared by several apps. This fetches the LIVE rules, replaces only the
// CHAOS PARTY block with firebase/chaos-party.rules (or inserts it if it isn't there yet) and writes the result to
// firebase/firestore.rules, which is git-ignored: the shared rules are never committed here.
// Run it right before deploying, then deploy with:
//   npx firebase-tools deploy --only firestore:rules --project gopinath-apps
// Reading the live rules needs a default project, so a temporary .firebaserc is written and removed afterwards.
import { existsSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { withFirebaseMcp } from './firebase-mcp.mjs';

const BEGIN = '    // ── CHAOS PARTY (begin)';
const END = '    // ── CHAOS PARTY (end)';
const block = readFileSync(new URL('../firebase/chaos-party.rules', import.meta.url), 'utf8').trimEnd();
if (!block.startsWith(BEGIN) || !block.endsWith(END)) throw new Error('firebase/chaos-party.rules must start and end with the CHAOS PARTY markers');

const rc = new URL('../.firebaserc', import.meta.url);
const tempRc = !existsSync(rc);
if (tempRc) writeFileSync(rc, JSON.stringify({ projects: { default: 'gopinath-apps' } }, null, 2) + '\n');
let live;
try {
  live = await withFirebaseMcp((call) => call('firebase_get_security_rules', { type: 'firestore' }));
} finally {
  if (tempRc) rmSync(rc);
}
if (!live.includes('service cloud.firestore')) throw new Error('Could not read live rules:\n' + live);

let merged;
if (live.includes(BEGIN)) {
  const a = live.indexOf(BEGIN);
  const b = live.indexOf(END) + END.length;
  if (b < a + END.length) throw new Error('CHAOS PARTY begin marker without an end marker in the live rules');
  merged = live.slice(0, a) + block + live.slice(b);
} else {
  // Insert before the shared users block or the catch-all, keeping every other app's rules verbatim.
  const users = live.indexOf('    match /users/{uid}/{rest=**}');
  const anchor = users >= 0 ? users : live.indexOf('    match /{document=**}');
  if (anchor < 0) throw new Error('No anchor found in live rules');
  merged = live.slice(0, anchor) + block + '\n\n\n' + live.slice(anchor);
}
// Every other app's text must be unchanged.
const strip = (s) => (s.includes(BEGIN) ? s.slice(0, s.indexOf(BEGIN)) + s.slice(s.indexOf(END) + END.length) : s).replace(/\s+/g, '');
if (strip(merged) !== strip(live)) throw new Error('Merge would change rules outside the CHAOS PARTY block');
writeFileSync(new URL('../firebase/firestore.rules', import.meta.url), merged);
writeFileSync(new URL('../firebase/firestore.live-backup.rules', import.meta.url), live);
console.log('Wrote firebase/firestore.rules (live backup: firebase/firestore.live-backup.rules). Both are git-ignored.');
