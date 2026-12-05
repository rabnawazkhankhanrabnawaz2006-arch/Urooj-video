const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_creator_1";
const BOB_UID = "bob_creator_2";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProfilePayload(uid, now) {
  return {
    userId: uid,
    displayName: "Alice Studio",
    email: "alice@example.com",
    photoUrl: "",
    preferredLanguage: "en",
    darkThemeEnabled: true,
    storageUsedBytes: 0,
    storageQuotaBytes: 2147483648,
    createdAt: now,
    updatedAt: now,
  };
}

function validProjectPayload(uid, now) {
  return {
    userId: uid,
    title: "Cyberpunk Neon Trailer",
    projectType: "TEXT_TO_VIDEO",
    status: "DRAFT",
    prompt: "Rainy neon alley in Tokyo with cinematic drone orbit",
    visualStyle: "Cinematic",
    aspectRatio: "16:9",
    platformPreset: "YouTube",
    resolution: "1080p",
    targetDurationSec: 30,
    renderedDurationSec: 0,
    characterBible: "Detective Akira in obsidian trench coat",
    scriptText: "Scene 1: Rain falls on neon asphalt.",
    voiceLanguage: "en-US",
    voiceGender: "Female",
    subtitleEnabled: true,
    filterName: "Teal & Orange",
    sceneCount: 1,
    completedScenes: 0,
    progressPercent: 0,
    localVideoPath: "",
    localAudioPath: "",
    localThumbnailPath: "",
    errorMessage: "",
    createdAt: now,
    updatedAt: now,
  };
}

function validScenePayload(uid, projectId, now) {
  return {
    userId: uid,
    projectId,
    orderIndex: 0,
    title: "Opening Rain Shot",
    visualPrompt: "Neon street reflections at night",
    narrationText: "The city never sleeps after midnight.",
    subtitleText: "The city never sleeps after midnight.",
    cameraMotion: "ZOOM_IN",
    transitionType: "CROSSFADE",
    durationSec: 6,
    status: "PENDING",
    localImagePath: "",
    localAudioPath: "",
    errorMessage: "",
    createdAt: now,
    updatedAt: now,
  };
}

function validHistoryPayload(uid, projectId, now) {
  return {
    userId: uid,
    projectId,
    actionType: "SCRIPT_GEN",
    title: "Generated 5-scene storyboard",
    detail: "Model: gemini-4-hydrogen",
    status: "SUCCESS",
    outputFormat: "JSON",
    durationSec: 30,
    fileSizeBytes: 4096,
    localOutputPath: "",
    createdAt: now,
    updatedAt: now,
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

test("Unauthenticated access is denied across all studio paths", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(
    unauth.collection("users").doc(ALICE_UID).collection("projects").doc("p1").set(validProjectPayload(ALICE_UID, now))
  );
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("history").get());
});

test("Owner can create, read, update, and delete UserProfile, Project, Scene, and History", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, created)));
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      darkThemeEnabled: false,
      preferredLanguage: "ur",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  const projRef = aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_1");
  await assertSucceeds(projRef.set(validProjectPayload(ALICE_UID, created)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertSucceeds(projRef.update({ title: "Renamed Trailer", updatedAt: new Date(Date.now() - 1000) }));

  const sceneRef = projRef.collection("scenes").doc("scene_1");
  await assertSucceeds(sceneRef.set(validScenePayload(ALICE_UID, "proj_1", created)));
  await assertSucceeds(projRef.collection("scenes").get());
  await assertSucceeds(
    sceneRef.update({
      status: "READY",
      localImagePath: "/data/user/0/app/files/studio/scene_1.png",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  const histRef = aliceDb.collection("users").doc(ALICE_UID).collection("history").doc("hist_1");
  await assertSucceeds(histRef.set(validHistoryPayload(ALICE_UID, "proj_1", created)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("history").get());

  await assertSucceeds(sceneRef.delete());
  await assertSucceeds(projRef.delete());
});

test("Cross-user isolation, ghost fields, @DocumentId injection, and orphan scenes are rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("alice_proj").set(validProjectPayload(ALICE_UID, created))
  );

  // Bob cannot read, list, update, or delete Alice's project
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("projects").doc("alice_proj").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("projects").doc("alice_proj").update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("projects").doc("alice_proj").delete());

  // Shadow update with ghost field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("alice_proj").update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // @DocumentId `id` field inside payload rejected
  const withId = { ...validProjectPayload(ALICE_UID, created), id: "bad_proj" };
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("bad_proj").set(withId));

  // Future timestamp rejected
  const future = new Date(Date.now() + 60000);
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("future_proj").set(validProjectPayload(ALICE_UID, future))
  );

  // Orphaned scene without parent project rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .doc("non_existent_proj")
      .collection("scenes")
      .doc("orphan_scene")
      .set(validScenePayload(ALICE_UID, "non_existent_proj", created))
  );

  // Immutable createdAt mutation rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("alice_proj").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

function validReleaseManifest(now) {
  return {
    versionCode: 2,
    versionName: "1.1.0",
    minSupportedVersionCode: 1,
    mandatory: false,
    releaseNotes: "Added OTA App Update System and video timeline enhancements.",
    apkUrl: "https://github.com/example/ai-video-studio/releases/download/v1.1.0/app-release.apk",
    sha256: "a".repeat(64),
    fileSizeBytes: 24500000,
    githubOwnerRepo: "example/ai-video-studio",
    publishedByEmail: "rabnawazkhankhanrabnawaz2006@gmail.com",
    publishedAtEpochMs: Date.now() - 500,
    updatedAt: now,
  };
}

test("OTA release manifest allows admin publish, signed-in read, and blocks non-admin or insecure HTTP URLs", async () => {
  const adminDb = testEnv.authenticatedContext("admin_uid", {
    email: "rabnawazkhankhanrabnawaz2006@gmail.com",
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);
  const manifest = validReleaseManifest(now);

  // Admin can publish active release manifest and archive document
  await assertSucceeds(adminDb.collection("app_config").doc("release_manifest").set(manifest));
  await assertSucceeds(adminDb.collection("app_releases").doc("v2").set(manifest));

  // Regular authenticated users can read updates, unauthenticated cannot
  await assertSucceeds(aliceDb.collection("app_config").doc("release_manifest").get());
  await assertSucceeds(aliceDb.collection("app_releases").get());
  await assertFails(unauthDb.collection("app_config").doc("release_manifest").get());

  // Non-admin user cannot publish or tamper with release manifest
  await assertFails(aliceDb.collection("app_config").doc("release_manifest").set(manifest));
  await assertFails(aliceDb.collection("app_releases").doc("v3").set(manifest));

  // Even admin cannot publish insecure HTTP URL or malformed SHA-256
  await assertFails(
    adminDb.collection("app_config").doc("release_manifest").set({
      ...manifest,
      apkUrl: "http://insecure.example.com/app.apk",
    })
  );
  await assertFails(
    adminDb.collection("app_config").doc("release_manifest").set({
      ...manifest,
      sha256: "short_hash",
    })
  );
});
