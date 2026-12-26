const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_studio_1";
const BOB_UID = "bob_studio_2";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validTrackPayload(userId, overrides = {}) {
  const ts = new Date(Date.now() - 2000);
  return {
    userId,
    title: "Neon Harbor Drive",
    prompt: "Dreamy synthwave track for midnight coastal driving",
    mode: "FULL_SONG",
    genre: "Synthwave",
    mood: "Midnight",
    bpm: 112,
    musicalKey: "Cm",
    summary: "Analog saw pads, punchy gated drums, and soaring chorus melody.",
    instrumental: false,
    favorite: false,
    drumStyle: "four_on_floor",
    leadTimbre: "saw_synth",
    bassStyle: "synth_octave",
    swingAmount: 0.05,
    instruments: ["Analog Pad", "Octave Bass", "Gated Snare", "Lead Synth"],
    sections: [
      {
        name: "Intro",
        lyrics: "",
        chords: ["Cm7", "Abmaj7", "Eb", "Bb"],
        bars: 4,
        energy: 0.45,
        melodyNotes: [60, 0, 63, 67, 70, 0, 67, 63],
      },
      {
        name: "Chorus",
        lyrics: "Headlights painting gold across the tide",
        chords: ["Abmaj7", "Eb", "Bb", "Cm7"],
        bars: 4,
        energy: 0.95,
        melodyNotes: [72, 72, 70, 67, 63, 67, 70, 0],
      },
    ],
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write any tracks", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("tracks").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("tracks")
      .doc("track_1")
      .set(validTrackPayload(ALICE_UID))
  );
});

test("Owner can create, list (ordered by createdAt desc), update favorite/title/sections, and delete", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const trackRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("tracks")
    .doc("track_1");

  await assertSucceeds(trackRef.set(validTrackPayload(ALICE_UID)));

  // Exact query from TrackRepository.observeTracks()
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("tracks")
      .orderBy("createdAt", "desc")
      .get()
  );

  // Favorite toggle partial update
  await assertSucceeds(
    trackRef.update({
      favorite: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Title rename partial update
  await assertSucceeds(
    trackRef.update({
      title: "Neon Harbor Drive (Remaster)",
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Sections lyric edit partial update
  await assertSucceeds(
    trackRef.update({
      sections: [
        {
          name: "Chorus",
          lyrics: "Updated skyline glowing bright",
          chords: ["Abmaj7", "Eb", "Bb", "Cm7"],
          bars: 4,
          energy: 0.95,
          melodyNotes: [72, 70, 67, 63],
        },
      ],
      updatedAt: new Date(Date.now() - 300),
    })
  );

  await assertSucceeds(trackRef.delete());
});

test("Empty tracks subcollection list succeeds for owner", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("tracks")
      .orderBy("createdAt", "desc")
      .get()
  );
});

test("Cross-user access is strictly denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("tracks")
      .doc("bob_track")
      .set(validTrackPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobTrackRef = aliceDb
    .collection("users")
    .doc(BOB_UID)
    .collection("tracks")
    .doc("bob_track");

  await assertFails(bobTrackRef.get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("tracks").get()
  );
  await assertFails(bobTrackRef.update({ favorite: true }));
  await assertFails(bobTrackRef.delete());
});

test("Rejects ghost fields, @DocumentId id field, invalid BPM, future timestamp, and immutable field mutation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const tracksCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("tracks");

  // Extra ghost field
  await assertFails(
    tracksCol.doc("t_ghost").set(validTrackPayload(ALICE_UID, { isAdmin: true }))
  );

  // @DocumentId `id` key must not be persisted
  await assertFails(
    tracksCol.doc("t_id").set(validTrackPayload(ALICE_UID, { id: "t_id" }))
  );

  // Invalid BPM out of bounds
  await assertFails(
    tracksCol.doc("t_bpm").set(validTrackPayload(ALICE_UID, { bpm: 999 }))
  );

  // Tampered future timestamp
  await assertFails(
    tracksCol
      .doc("t_future")
      .set(validTrackPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  // Immutable createdAt mutation on update
  await assertSucceeds(tracksCol.doc("t_ok").set(validTrackPayload(ALICE_UID)));
  await assertFails(
    tracksCol.doc("t_ok").update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
});
