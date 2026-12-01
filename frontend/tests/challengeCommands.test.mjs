import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { registerHooks } from "node:module";
import { test } from "node:test";

// Node strips TypeScript types. Resolve the project's extensionless Vite imports.
registerHooks({
  resolve(specifier, context, nextResolve) {
    if (context.parentURL?.endsWith(".ts") && /^\.\.?\//.test(specifier)) {
      return nextResolve(`${specifier}.ts`, context);
    }
    return nextResolve(specifier, context);
  },
});

const { commandSnapshot, executeCommand, restoreActionCommands, restoreCommand } = await import("../src/utils/challengeCommands.ts");
const { commandStorageKey, decodePendingCommand } = await import("../src/utils/pendingCommand.ts");
const { apiErrorMessage, retryDeadline } = await import("../src/api/errors.ts");
const { ApiError, InvalidResponseError, NetworkError } = await import("../src/api/client.ts");
const { getChallenges } = await import("../src/api/challenge.ts");

const actorId = randomUUID();
const inviteeId = randomUUID();
const challengeId = randomUUID();
const title = "Desafio";
const request = { inviteeId, title, description: null, stakePerParticipant: 20 };
const create = { action: "create", request };
const confirm = { action: "confirm", challengeId, title, creatorId: actorId, inviteeId, winnerId: inviteeId };

const challenge = {
  id: challengeId, creatorId: actorId, inviteeId, title, description: null,
  stakePerParticipant: 20, status: "OPEN", createdAt: "2026-12-01T00:00:00Z",
  acceptedAt: null, settledAt: null,
};

function stub(object, key, value) {
  const previous = Object.getOwnPropertyDescriptor(object, key);
  Object.defineProperty(object, key, { configurable: true, writable: true, value });
  return () => {
    if (previous) Object.defineProperty(object, key, previous);
    else delete object[key];
  };
}

function setup(t, id, slot) {
  const storage = new Map();
  const key = commandStorageKey(id, slot);
  const calls = [];
  let implementation = () => { throw new Error("Unexpected fetch"); };
  const restoreFetch = stub(globalThis, "fetch", (...args) => {
    calls.push(args);
    return implementation(...args);
  });
  const restoreStorage = stub(globalThis, "sessionStorage", {
    get length() { return storage.size; },
    key: (index) => [...storage.keys()][index] ?? null,
    getItem: (key) => storage.get(key) ?? null,
    setItem: (key, value) => storage.set(key, value),
    removeItem: (key) => storage.delete(key),
  });
  t.after(() => {
    restoreFetch();
    restoreStorage();
  });
  const state = () => commandSnapshot(key) ?? restoreCommand(id, slot);
  const setFetch = (handler) => { implementation = handler; };
  return { key, storage, state, calls, setFetch, submit: (draft) => executeCommand(id, slot, state(), draft) };
}

function jsonResponse(data, { status = 200, headers } = {}) {
  return { status, ok: status >= 200 && status < 300, headers: new Headers(headers), json: async () => data };
}

function rejection(status, detail, headers = {}) {
  return jsonResponse({ type: "about:blank", status, detail }, { status, headers });
}

test("Retry-After supports seconds, HTTP dates, and invalid or expired values", () => {
  const now = Date.UTC(2026, 11, 1);
  assert.equal(retryDeadline(" 003 ", now), now + 3000);
  assert.equal(retryDeadline("Tue, 01 Dec 2026 00:00:03 GMT", now), now + 3000);
  assert.equal(retryDeadline("Tuesday, 01-Dec-26 00:00:03 GMT", now), now + 3000);
  assert.equal(retryDeadline("Tue Dec  1 00:00:03 2026", now), now + 3000);
  for (const invalid of [null, "", "0", "1.5", "-2", "1e3", "text", "Wed, 31 Feb 2027 00:00:00 GMT", "Mon, 30 Nov 2026 00:00:00 GMT"]) {
    assert.equal(retryDeadline(invalid, now), 0);
  }
});

test("legacy creation and confirmation keep their original context and payload", () => {
  const context = { actorId, idempotencyKey: randomUUID() };
  assert.deepEqual(decodePendingCommand(JSON.stringify({ context, request }), actorId, "create"), {
    ...create, context, retryAt: 0,
  });
  assert.deepEqual(decodePendingCommand(JSON.stringify({ context, ...confirm }), actorId, "action"), {
    ...confirm, context, retryAt: 0,
  });
  assert.throws(() => decodePendingCommand(JSON.stringify({ context, ...confirm }), inviteeId, "action"));
});

test("new creation is persisted before POST and concurrent views cannot resubmit", async (t) => {
  const { key, storage, state, submit, calls, setFetch } = setup(t, actorId, "create");
  let respond;
  const originalState = state();
  setFetch((path, options) => {
    assert.equal(path, "/api/challenges");
    const saved = JSON.parse(storage.get(key));
    assert.equal(saved.context.actorId, options.headers.get("X-Actor-Id"));
    assert.equal(saved.context.idempotencyKey, options.headers.get("Idempotency-Key"));
    assert.deepEqual(saved.request, JSON.parse(options.body));
    return new Promise((resolve) => { respond = resolve; });
  });
  const first = submit(create);
  assert.equal(restoreCommand(actorId, "create").pending.action, "create");
  assert.equal(restoreCommand(inviteeId, "create").pending, null);
  await submit(create);
  assert.equal(calls.length, 1);
  respond(jsonResponse(challenge, { status: 201 }));
  await first;
  assert.equal(storage.has(key), false);
  assert.ok(state().success);
  assert.equal(state().refresh, 1);
  await executeCommand(actorId, "create", originalState, create);
  assert.equal(calls.length, 1);
});

for (const action of ["accept", "cancel", "confirm"]) {
  test(`${action} keeps its original target and body on a successful same-key replay`, async (t) => {
    const id = action === "accept" ? inviteeId : action === "confirm" ? actorId : randomUUID();
    const { key, storage, submit, state, calls, setFetch } = setup(t, id, "action");
    const draft = action === "confirm" ? confirm : { action, challengeId, title };
    setFetch(() =>
      Promise.reject(new TypeError("connection lost")));
    await submit(draft);
    const saved = JSON.parse(storage.get(key));
    assert.ok(state().pending);
    setFetch(() => Promise.resolve(jsonResponse(challenge)));
    await submit({ ...draft, challengeId: randomUUID() });

    const [original, retry] = calls;
    for (const [path, options] of [original, retry]) {
      assert.equal(path, `/api/challenges/${challengeId}/${action}`);
      assert.equal(options.headers.get("Idempotency-Key"), saved.context.idempotencyKey);
      assert.equal(options.headers.get("X-Actor-Id"), id);
      assert.equal(options.body, action === "confirm" ? JSON.stringify({ winnerId: inviteeId }) : null);
    }
    assert.equal(state().pending, null);
    assert.ok(state().success);
    assert.equal(state().refresh, 1);
  });
}

test("503 persists cooldown, blocks early retries and retains the command after a later conflict", async (t) => {
  const id = randomUUID();
  const { key, storage, state, submit, calls, setFetch } = setup(t, id, "action");
  const clock = Date.now();
  let currentTime = clock;
  t.after(stub(Date, "now", () => currentTime));
  setFetch(() =>
    Promise.resolve(rejection(503, "Operation temporarily unavailable", { "Retry-After": "1" })));
  await submit({ action: "accept", challengeId, title });
  const stored = JSON.parse(storage.get(key));
  assert.equal(stored.retryAt, clock + 1000);
  assert.equal(restoreCommand(id, "action").pending.retryAt, stored.retryAt);
  await submit();
  assert.equal(calls.length, 1);
  currentTime = clock + 1000;
  setFetch(() => Promise.resolve(rejection(409, "Cannot transtion challenge from ACCEPTED to ACCEPTED")));
  await submit();
  assert.match(state().error, /estado atual/);
  assert.deepEqual(JSON.parse(storage.get(key)), stored);
});

test("a recovered creation reuses its legacy request and key", async (t) => {
  const id = randomUUID();
  const { key, storage, state, submit, calls, setFetch } = setup(t, id, "create");
  const context = { actorId: id, idempotencyKey: randomUUID() };
  storage.set(key, JSON.stringify({ context, request }));
  setFetch(() => Promise.resolve(jsonResponse({ ...challenge, creatorId: id }, { status: 201 })));
  await submit({ ...create, request: { ...request, title: "Outra proposta" } });
  assert.equal(calls[0][1].headers.get("Idempotency-Key"), context.idempotencyKey);
  assert.deepEqual(JSON.parse(calls[0][1].body), request);
  assert.ok(state().success);
  assert.equal(storage.has(key), false);
});

test("a malformed conflict response cannot release a new command", async (t) => {
  const { key, storage, state, submit, setFetch } = setup(t, randomUUID(), "action");
  setFetch(() => Promise.resolve(jsonResponse({ status: 409 }, { status: 409 })));
  await submit({ action: "accept", challengeId, title });
  assert.ok(state().pending);
  assert.ok(storage.has(key));
});

test("a first insufficient balance rejection releases the slot", async (t) => {
  const { key, storage, state, submit, setFetch } = setup(t, randomUUID(), "action");
  setFetch(() => Promise.resolve(
    rejection(409, "Insufficient available balance to accept challenge"),
  ));
  await submit({ action: "accept", challengeId, title });
  assert.match(state().error, /Saldo disponível insuficiente/);
  assert.equal(storage.has(key), false);
});

test("idempotency conflict after recovery keeps the legacy key and differs from balance and state conflicts", async (t) => {
  const id = randomUUID();
  const { key, storage, state, submit, setFetch } = setup(t, id, "action");
  const context = { actorId: id, idempotencyKey: randomUUID() };
  storage.set(key, JSON.stringify({ action: "cancel", challengeId, title, context }));
  const detail = "Idempotency-Key has already been used with a different payload";
  setFetch(() => Promise.resolve(rejection(409, detail)));
  await submit();
  assert.match(state().error, /chave de idempotência/);
  assert.equal(JSON.parse(storage.get(key)).context.idempotencyKey, context.idempotencyKey);
});

test("a legacy pending accept with insufficient balance does not block accepting another challenge", async (t) => {
  const id = randomUUID();
  const { key, storage, calls, setFetch } = setup(t, id, "action");
  const newChallengeId = randomUUID();
  const context = { actorId: id, idempotencyKey: randomUUID() };
  const legacy = { action: "accept", challengeId, title, context };
  storage.set(key, JSON.stringify(legacy));

  const current = (target) => commandSnapshot(commandStorageKey(id, "action", target)) ??
    restoreCommand(id, "action", target);
  const sendAction = (target, draft) => executeCommand(id, "action", current(target), draft, target);

  setFetch(() => Promise.resolve(rejection(409, "Insufficient available balance to accept challenge")));
  await sendAction(challengeId);
  assert.match(current(challengeId).error, /Saldo disponível insuficiente/);
  assert.equal(current(challengeId).pending.context.idempotencyKey, context.idempotencyKey);

  setFetch(() => Promise.resolve(jsonResponse({ ...challenge, id: newChallengeId, status: "ACCEPTED" })));
  await sendAction(newChallengeId, { action: "accept", challengeId: newChallengeId, title });
  assert.equal(calls[1][0], `/api/challenges/${newChallengeId}/accept`);
  assert.notEqual(calls[1][1].headers.get("Idempotency-Key"), context.idempotencyKey);
  assert.match(current(newChallengeId).success, /aceito/);
  assert.equal(restoreActionCommands(id).states.get(challengeId).pending.context.idempotencyKey,
    context.idempotencyKey);
  assert.equal(restoreActionCommands(id).states.has(newChallengeId), false);

  setFetch(() => Promise.resolve(jsonResponse({ ...challenge, status: "ACCEPTED" })));
  await sendAction(challengeId);
  assert.equal(calls[2][0], `/api/challenges/${challengeId}/accept`);
  assert.equal(calls[2][1].headers.get("Idempotency-Key"), context.idempotencyKey);
  assert.equal(storage.has(key), false);
});

test("two challenge actions can remain pending and be recovered independently", async (t) => {
  const id = randomUUID();
  const { calls, setFetch } = setup(t, id, "action");
  const targets = [challengeId, randomUUID()];
  let rejectFirst;
  setFetch(() => calls.length === 1
    ? new Promise((_, reject) => { rejectFirst = reject; })
    : Promise.reject(new TypeError("offline")));
  const sendAction = (target) => {
    const key = commandStorageKey(id, "action", target);
    const state = commandSnapshot(key) ?? restoreCommand(id, "action", target);
    return executeCommand(id, "action", state, { action: "accept", challengeId: target, title }, target);
  };

  const first = sendAction(targets[0]);
  await sendAction(targets[0]);
  await sendAction(targets[1]);
  rejectFirst(new TypeError("connection lost"));
  await first;

  assert.equal(calls.length, 2);
  const { states, storageError } = restoreActionCommands(id);
  assert.equal(storageError, null);
  assert.deepEqual([...states.keys()], targets);
  for (const target of targets) {
    assert.equal(states.get(target).pending.challengeId, target);
  }
  assert.equal(restoreActionCommands(randomUUID()).states.size, 0);
});

test("invalid storage records and rejected writes block fetch without discarding the previous bytes", async (t) => {
  const { key, storage, state, submit, calls } = setup(t, randomUUID(), "action");
  for (const raw of ["{", "null", JSON.stringify({ action: "future" })]) {
    storage.set(key, raw);
    assert.ok(state().storageError);
    await submit({ action: "cancel", challengeId, title });
    assert.equal(storage.get(key), raw);
  }
  storage.delete(key);
  sessionStorage.getItem = () => { throw new Error("Storage blocked"); };
  await submit({ action: "cancel", challengeId, title });
  assert.ok(state().storageError);
  assert.equal(calls.length, 0);
});

test("a failed first write blocks POST", async (t) => {
  const { state, submit, calls } = setup(t, randomUUID(), "action");
  sessionStorage.setItem = () => { throw new Error("Storage full"); };
  await submit({ action: "cancel", challengeId, title });
  assert.ok(state().storageError);
  assert.equal(calls.length, 0);
});

test("invalid success bodies and HTTP 500 keep commands recoverable", async (t) => {
  const { key, storage, state, submit, setFetch } = setup(t, randomUUID(), "action");
  setFetch(() => Promise.resolve(jsonResponse({})));
  await submit({ action: "cancel", challengeId, title });
  const saved = storage.get(key);
  assert.match(state().error, /resposta inválida/);
  setFetch(() => Promise.resolve(rejection(500, "Unexpected")));
  await submit();
  assert.match(state().error, /erro inesperado/);
  assert.equal(storage.get(key), saved);
});

test("a failed cleanup keeps the confirmed success and original key through a failed GET", async (t) => {
  const { key, storage, state, submit, setFetch } = setup(t, randomUUID(), "action");
  sessionStorage.removeItem = () => { throw new Error("Storage blocked"); };
  setFetch((path, options) => {
    if (options.method === "GET") return Promise.reject(new TypeError("GET failed"));
    return Promise.resolve(jsonResponse({ ...challenge, status: "CANCELLED" }));
  });
  await submit({ action: "cancel", challengeId, title });
  await assert.rejects(getChallenges(actorId), NetworkError);
  assert.ok(state().success);
  assert.ok(state().storageError);
  assert.equal(state().refresh, 1);
  assert.equal(state().pending.context.idempotencyKey, JSON.parse(storage.get(key)).context.idempotencyKey);
});

test("GET uses the actor and no idempotency key, classifies failure and accepts a fresh list", async (t) => {
  const controller = new AbortController();
  const { setFetch } = setup(t, randomUUID(), "create");
  setFetch((path, options) => {
    assert.equal(path, "/api/challenges");
    assert.equal(options.headers.get("X-Actor-Id"), actorId);
    assert.equal(options.headers.has("Idempotency-Key"), false);
    assert.equal(options.cache, "no-store");
    assert.equal(options.signal, controller.signal);
    return Promise.resolve(jsonResponse({}));
  });
  await assert.rejects(getChallenges(actorId, controller.signal), InvalidResponseError);
  setFetch(() => Promise.resolve(jsonResponse([
    { challenge: { ...challenge, status: "CANCELLED" }, confirmations: [], winnerId: null },
  ])));
  const response = await getChallenges(actorId, controller.signal);
  assert.equal(response.data[0].challenge.status, "CANCELLED");
  assert.match(apiErrorMessage(new ApiError(503)), /temporariamente/);
});
