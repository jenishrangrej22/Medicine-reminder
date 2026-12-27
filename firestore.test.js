const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validMedicine(uid = ALICE_UID, overrides = {}) {
  const now = new Date(Date.now() - 5000);
  return {
    userId: uid,
    name: "Paracetamol",
    dosage: "1 tablet",
    hour: 8,
    minute: 30,
    ampm: "AM",
    days: ["Mon", "Wed", "Fri"],
    type: "Pill",
    instruction: "After food",
    enabled: true,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validDoseLog(uid = ALICE_UID, medicineId = "med_1", dateKey = "2026-12-23", overrides = {}) {
  const now = new Date(Date.now() - 5000);
  return {
    userId: uid,
    medicineId,
    dateKey,
    status: "taken",
    createdAt: now,
    updatedAt: now,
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

test("Unauthenticated users cannot read or write medicines or doseLogs", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("medicines").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("medicines").doc("med_1").set(validMedicine())
  );
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("doseLogs").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("doseLogs").doc("med_1_2026-12-23").set(validDoseLog())
  );
});

test("Owner can list, create, update, toggle, and delete medicines", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const medsRef = aliceDb.collection("users").doc(ALICE_UID).collection("medicines");

  // Empty list query succeeds
  await assertSucceeds(medsRef.get());

  // Valid create payload (no @DocumentId `id` field)
  const med = validMedicine();
  await assertSucceeds(medsRef.doc("med_1").set(med));

  // Partial update of mutable fields succeeds
  await assertSucceeds(
    medsRef.doc("med_1").update({
      dosage: "2 tablets",
      enabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field on create
  await assertFails(
    medsRef.doc("med_ghost").set(validMedicine(ALICE_UID, { id: "med_ghost" }))
  );

  // Reject invalid day / hour / minute / enum
  await assertFails(medsRef.doc("med_bad_hr").set(validMedicine(ALICE_UID, { hour: 13 })));
  await assertFails(medsRef.doc("med_bad_min").set(validMedicine(ALICE_UID, { minute: 60 })));
  await assertFails(medsRef.doc("med_bad_day").set(validMedicine(ALICE_UID, { days: ["Funday"] })));
  await assertFails(medsRef.doc("med_empty_days").set(validMedicine(ALICE_UID, { days: [] })));
  await assertFails(medsRef.doc("med_bad_type").set(validMedicine(ALICE_UID, { type: "Syrup" })));

  // Reject future timestamp
  await assertFails(
    medsRef.doc("med_future").set(validMedicine(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  // Reject immutable createdAt mutation
  await assertFails(
    medsRef.doc("med_1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Delete succeeds
  await assertSucceeds(medsRef.doc("med_1").delete());
});

test("Cross-user access to medicines and doseLogs is denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(BOB_UID).collection("medicines").doc("med_b").set(validMedicine(BOB_UID));
    await db.collection("users").doc(BOB_UID).collection("doseLogs").doc("med_b_2026-12-23").set(validDoseLog(BOB_UID, "med_b"));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("medicines").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("medicines").doc("med_b").get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("medicines").doc("med_b").update({
      name: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("medicines").doc("med_b").delete());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("doseLogs").get());
});

test("Owner can create, update, query by date range, and delete doseLogs", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const logsRef = aliceDb.collection("users").doc(ALICE_UID).collection("doseLogs");

  // Create with deterministic ID matching medicineId_dateKey
  await assertSucceeds(logsRef.doc("med_1_2026-12-23").set(validDoseLog()));

  // Query range matching Kotlin repository
  await assertSucceeds(
    logsRef.where("dateKey", ">=", "2026-12-20").where("dateKey", "<=", "2026-12-26").get()
  );

  // Update status from taken -> skipped
  await assertSucceeds(
    logsRef.doc("med_1_2026-12-23").update({
      status: "skipped",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject mismatched document ID vs medicineId_dateKey
  await assertFails(logsRef.doc("wrong_id").set(validDoseLog()));

  // Reject invalid status
  await assertFails(
    logsRef.doc("med_1_2026-12-24").set(validDoseLog(ALICE_UID, "med_1", "2026-12-24", { status: "pending" }))
  );

  // Reject immutable field mutation
  await assertFails(
    logsRef.doc("med_1_2026-12-23").update({
      medicineId: "med_2",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Delete succeeds
  await assertSucceeds(logsRef.doc("med_1_2026-12-23").delete());
});
