import test from "node:test";
import assert from "node:assert/strict";
import { calculateTeamMessagePrice, sanitizeTeamAttachments, TEAM_MESSAGE_RATES } from "../src/teams-sqwad-native.js";

const UID = "user123";
const ownUrl = (name) =>
  "https://firebasestorage.googleapis.com/v0/b/bqsqwadai.appspot.com/o/" +
  encodeURIComponent(`users/${UID}/uploads/team-audio/team1/${name}`) + "?alt=media&token=abc";

test("text is billed per line with a one-line minimum", () => {
  assert.equal(calculateTeamMessagePrice({ text: "hello" }), 0.00003);
  assert.equal(calculateTeamMessagePrice({ text: "a\nb\nc" }), 0.00009);
  assert.equal(calculateTeamMessagePrice({ text: "   " }), 0);
});

test("voice notes are billed per started 30 seconds", () => {
  assert.equal(calculateTeamMessagePrice({ text: "", attachments: [{ mimeType: "audio/mp4", durationSec: 12 }] }), 0.00001);
  assert.equal(calculateTeamMessagePrice({ text: "", attachments: [{ mimeType: "audio/mp4", durationSec: 61 }] }), 0.00003);
});

test("photos, videos and files use their exact rates", () => {
  assert.equal(calculateTeamMessagePrice({ attachments: [{ mimeType: "image/jpeg" }] }), TEAM_MESSAGE_RATES.image);
  assert.equal(calculateTeamMessagePrice({ attachments: [{ mimeType: "video/mp4", durationSec: 125 }] }), 0.00009);
  assert.equal(calculateTeamMessagePrice({ attachments: [{ mimeType: "application/pdf" }] }), TEAM_MESSAGE_RATES.file);
  assert.equal(calculateTeamMessagePrice({ text: "hi", attachments: [{ mimeType: "audio/mp4", durationSec: 30 }] }), 0.00004);
});

test("attachments must be the sender's own uploads", () => {
  const ok = sanitizeTeamAttachments([{ id: "v1", name: "Voice Note", mimeType: "audio/mp4", url: ownUrl("v1.m4a"), durationSec: 14.2 }], UID);
  assert.equal(ok.length, 1);
  assert.equal(ok[0].durationSec, 14.2);
  assert.throws(() => sanitizeTeamAttachments([{ mimeType: "audio/mp4", url: "https://evil.example/x.m4a" }], UID));
  assert.throws(() => sanitizeTeamAttachments([{ mimeType: "audio/mp4", url: ownUrl("v1.m4a").replace(UID, "someoneelse") }], UID));
  assert.throws(() => sanitizeTeamAttachments("nope", UID));
  assert.deepEqual(sanitizeTeamAttachments(undefined, UID), []);
});
