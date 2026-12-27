import test from "node:test";
import assert from "node:assert/strict";
import { createFixture } from "./demo.mjs";
const id = () => crypto.randomUUID();
const near = { lat: 3.12846, lng: 101.65057 }, far = { lat: 3.12034, lng: 101.65403 };
test("campus integration with hosted migrations", async (t) => {
  const { respond, db, rpc } = await createFixture();
  t.after(() => db.close());
  async function call(path, method = "GET", body, who = "reporter", status = 200, key = id()) {
    const res = await respond(
      new Request("http://localhost/v1" + path, {
        method,
        body: JSON.stringify(body),
        headers: {
          authorization: "Bearer treeguard-fixture-" + who,
          "content-type": "application/json",
          "idempotency-key": key,
        },
      }),
    );
    const value = await res.json();
    assert.equal(res.status, status, path + " " + JSON.stringify(value));
    return value;
  }
  const pref = (enabled, who) =>
    call("/me/alerts", "PATCH", { targeted_enabled: enabled, broadcast_enabled: enabled }, who);
  const spot = (pin, key) => call("/parking/spot", "PUT", pin, "reporter", 200, key);
  const area = "/parking/areas/" + id();
  const inbox = async (who) => (await call("/alerts", "GET", undefined, who)).alerts;
  await t.test("verified profile defaults, role delegation, revocation and last admin", async () => {
    assert.equal((await rpc("m1_me", { actor: "new-user" })).role, "reporter");
    const role = (actor, target, new_role) => rpc("m1_set_role", { actor, target, new_role });
    await assert.rejects(role("new-user", "new-user", "admin"), /ADMIN_REQUIRED/);
    await assert.rejects(role("demo-admin", "demo-admin", "reporter"), /LAST_ADMIN/);
    await role("demo-admin", "new-user", "admin");
    assert.equal((await rpc("m1_me", { actor: "new-user" })).role, "admin");
    await role("demo-admin", "new-user", "reporter");
    await assert.rejects(role("new-user", "demo-reporter", "admin"), /ADMIN_REQUIRED/);
  });
  await t.test("map paging, privacy, photo flags, closure and invalid queries", async () => {
    await call("/zones", "GET", undefined, "missing", 401);
    await call("/zones?bbox=0,0,3", "GET", undefined, "admin", 422);
    const page = await call("/zones?limit=1");
    assert.equal(page.zones.length, 1);
    assert.equal((await call("/zones?cursor=" + page.next_cursor)).zones.length, 1);
    const zone = await call("/zones/" + page.zones[0].id);
    assert.equal(zone.reports.length, 2);
    assert.ok(!/note|owner_uid|object_key|flagger/.test(JSON.stringify(zone)));
    const path = "/reports/" + zone.reports[0].report_id + "/flags";
    const flag = () => call(path, "POST", { reason: "unrelated" }, "admin");
    assert.deepEqual(await flag(), await flag());
    await call(path, "POST", { reason: "bad" }, "admin", 422);
    assert.deepEqual((await call("/zones/00000000-0000-4000-8000-000000000003")).reports, []);
  });
  await t.test("private areas, cap, editing and replay after clearing a spot", async () => {
    await call(area, "PUT", { ...near, label: "Faculty" });
    await call(area, "PUT", { ...far, label: "Library" }, "admin", 404);
    await call(area, "DELETE", undefined, "admin");
    assert.equal((await call("/parking")).locations[0].label, "Faculty");
    for (let i = 0; i < 2; i++) {
      await call("/parking/areas/" + id(), "PUT", { ...far, label: "Area " + i });
    }
    await call("/parking/areas/" + id(), "PUT", { ...far, label: "Full" }, "reporter", 409);
    await call(area, "PUT", { ...near, label: "Updated" });
    await call("/parking/spot", "PUT", { lat: 0, lng: 0 }, "admin", 422);
    const key = id(), saved = await spot(near, key);
    await call("/parking/spot", "DELETE");
    assert.deepEqual(await spot(near, key), saved);
    assert.equal((await call("/parking")).locations.length, 3);
    await call("/parking/spot", "PUT", far, "reporter", 409, key);
  });
  let zone;
  const publish = (actor, category = "leaning_tree") =>
    rpc("m2_publish", {
      actor,
      body: {
        ...near,
        category,
        report_id: id(),
        captured_at: new Date().toISOString(),
        location_source: "manual",
      },
      digest: id(),
      photo_key: id(),
    });
  await t.test("two reporters, near/far, one delivery for overlapping points, owner-only read, lease cancellation", async () => {
    await pref(true);
    await pref(true, "admin");
    await spot(near);
    await call("/parking/spot", "PUT", far, "admin");
    await call("/devices/" + id(), "PUT", { token: "local-device" });
    zone = (await publish("demo-admin")).zone_id;
    assert.equal((await inbox()).length, 0);
    await publish("second-reporter");
    assert.equal((await inbox("admin")).length, 0);
    const alerts = await inbox();
    assert.equal(alerts.length, 1);
    assert.equal(alerts[0].zone_id, zone);
    const path = "/alerts/" + alerts[0].id + "/read";
    await call(path, "PUT", {}, "admin", 404);
    await call(path, "PUT", {});
    await call(path, "PUT", {});
    assert.ok((await inbox())[0].read_at);
    const [lease] = await rpc("claim_push", {});
    assert.equal((await rpc("push_target", { lease })).token, "local-device");
    assert.equal((await rpc("claim_push", {})).length, 0);
    await pref(false);
    assert.equal(await rpc("push_target", { lease }), null);
    await rpc("finish_push", { lease, outcome: "cancelled", registration: null, delay_seconds: 0 });
    await call("/admin/zones/" + zone + "/resolve", "POST", { reason: "hazard_cleared" }, "admin");
    assert.equal((await inbox())[0].zone_state, "resolved");
    assert.ok(!(await call("/zones")).zones.some((z) => z.id === zone));
  });
  await t.test("expired spot and far areas do not qualify", async () => {
    await pref(true);
    await call(area, "DELETE");
    await db.exec(
      "update treeguard.parked_spots set expires_at=now()-interval '1 second' where expires_at is not null",
    );
    await publish("demo-admin", "blocked_road");
    await publish("second-reporter", "blocked_road");
    assert.equal((await inbox()).length, 1);
    assert.equal((await call("/parking")).locations.length, 2);
  });
  await t.test("admin broadcast, opt-out, retry, audit and throttling", async () => {
    const key = id(), path = "/admin/broadcasts", msg = { message: "Test bulletin" };
    await call(path, "POST", msg, "reporter", 403);
    await pref(false, "admin");
    const post = () => call(path, "POST", msg, "admin", 202, key);
    assert.deepEqual(await post(), await post());
    await call(path, "POST", msg, "admin", 429);
    assert.equal((await inbox("admin")).length, 0);
    assert.equal((await inbox())[0].message, msg.message);
    assert.equal(
      (await db.query("select * from treeguard.admin_audit where action='broadcast'")).rows.length,
      1,
    );
    const [lease] = await rpc("claim_push", {});
    await rpc("finish_push", {
      lease,
      outcome: "invalid",
      registration: "local-device",
      delay_seconds: 0,
    });
    assert.equal((await db.query("select * from treeguard.devices where fcm_token='local-device'")).rows.length, 0);
  });
  await t.test("map quota is isolated per account", async () => {
    for (let i = 0; i < 60; i++) {
      await rpc("consume_quota", { actor: "quota-user", route_name: "zones" });
    }
    await assert.rejects(
      rpc("consume_quota", { actor: "quota-user", route_name: "zones" }),
      /RATE_LIMIT/,
    );
    await call("/zones");
  });
  await t.test("downgrade, requalification within the original deadline, duplicate suppression", async () => {
    await spot(near);
    const first = await publish("demo-admin", "fallen_tree");
    const second = await publish("demo-reporter", "fallen_tree");
    assert.equal(second.zone_state, "corroborated");
    const alerts = async () => (await inbox()).filter((a) => a.zone_id === first.zone_id);
    assert.equal((await alerts()).length, 1);
    await call("/admin/reports/" + second.report_id + "/actions", "POST", {
      action: "hide_photo",
      reason: "personal_info",
    }, "admin");
    assert.equal((await alerts())[0].zone_state, "community_reported");
    assert.equal((await publish("new-user", "fallen_tree")).zone_state, "corroborated");
    assert.equal((await alerts()).length, 1);
    await db.exec("update treeguard.profiles set state='disabled' where uid='new-user'");
    await assert.rejects(rpc("m1_set_role", {actor:"demo-admin",target:"new-user",new_role:"admin"}), /TARGET_DISABLED/);
    assert.equal((await alerts())[0].zone_state, "community_reported");
  });
  await t.test("last admin protected, deletion unpublishes evidence and cleanup acknowledges media", async () => {
    await call("/me", "DELETE", undefined, "admin", 409);
    await call("/me", "DELETE");
    const keys = await rpc("sweep_media", { deleted: [] });
    assert.ok(keys.includes("fixture-11.jpg"));
    await rpc("sweep_media", { deleted: keys });
    assert.equal(
      (await db.query("select * from treeguard.reports where owner_uid='demo-reporter'")).rows.length,
      0,
    );
  });
});
