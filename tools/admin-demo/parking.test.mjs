import test from "node:test";
import assert from "node:assert/strict";
import { createFixture } from "./demo.mjs";

const { db, respond, rpc } = await createFixture();
test.after(() => db.close());

const car = { lat: 3.12034, lng: 101.65403 };

// Sends one request to the test server, like the app does.
async function send(who, method, path, body, key = crypto.randomUUID()) {
  const response = await respond(new Request("http://localhost/v1" + path, {
    method,
    body: JSON.stringify(body),
    headers: {
      "authorization": "Bearer treeguard-fixture-" + who,
      "content-type": "application/json",
      "idempotency-key": key,
    },
  }));
  return { status: response.status, data: await response.json() };
}

test("a cleared parked spot is gone", async () => {
  await send("reporter", "PUT", "/parking/spot", car);
  const before = await send("reporter", "GET", "/parking");
  assert.equal(before.data.locations.length, 1);

  await send("reporter", "DELETE", "/parking/spot");
  const after = await send("reporter", "GET", "/parking");
  assert.equal(after.data.locations.length, 0);
});