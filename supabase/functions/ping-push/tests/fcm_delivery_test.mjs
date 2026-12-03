import test from 'node:test';
import assert from 'node:assert/strict';
import {
  fcmRetryDelayMs,
  isRetryableFcmStatus,
  isUnregisteredFcmToken,
  sendFcmWithRetry,
} from '../fcm_delivery.ts';

test('retries throttling, timeouts, and server failures only', () => {
  for (const status of [408, 425, 429, 500, 502, 599]) {
    assert.equal(isRetryableFcmStatus(status), true, `status ${status}`);
  }
  for (const status of [200, 400, 401, 403, 404]) {
    assert.equal(isRetryableFcmStatus(status), false, `status ${status}`);
  }
});

test('only explicitly unregistered tokens are removed', () => {
  assert.equal(isUnregisteredFcmToken(404, '{"error":{"status":"NOT_FOUND"}}'), false);
  assert.equal(isUnregisteredFcmToken(404, 'UNREGISTERED'), true);
  assert.equal(isUnregisteredFcmToken(400, 'registration-token-not-registered'), true);
  assert.equal(isUnregisteredFcmToken(403, 'UNREGISTERED'), false);
});

test('retry delay is exponential and bounded', () => {
  assert.deepEqual([0, 1, 2, 3, 4].map(fcmRetryDelayMs), [250, 500, 1000, 1000, 1000]);
});


test('retries transient HTTP responses and succeeds when the provider recovers', async () => {
  const statuses = [503, 429, 200];
  const delays = [];
  let calls = 0;
  const response = await sendFcmWithRetry(
    async () => new Response('result', { status: statuses[calls++] }),
    3,
    async (milliseconds) => { delays.push(milliseconds); },
  );
  assert.equal(response.status, 200);
  assert.equal(calls, 3);
  assert.deepEqual(delays, [250, 500]);
});

test('does not retry permanent provider failures', async () => {
  let calls = 0;
  const response = await sendFcmWithRetry(
    async () => { calls += 1; return new Response('denied', { status: 403 }); },
    3,
    async () => assert.fail('permanent responses must not be delayed'),
  );
  assert.equal(response.status, 403);
  assert.equal(calls, 1);
});

test('retries transport exceptions and returns the final provider response after exhaustion', async () => {
  const delays = [];
  let calls = 0;
  const recovered = await sendFcmWithRetry(
    async () => {
      calls += 1;
      if (calls === 1) throw new TypeError('network reset');
      return new Response('ok', { status: 200 });
    },
    3,
    async (milliseconds) => { delays.push(milliseconds); },
  );
  assert.equal(recovered.status, 200);
  assert.deepEqual(delays, [250]);

  calls = 0;
  const exhausted = await sendFcmWithRetry(
    async () => { calls += 1; return new Response('busy', { status: 503 }); },
    2,
    async () => {},
  );
  assert.equal(exhausted.status, 503);
  assert.equal(calls, 2);
});


test('sendFcmWithRetry retries transient responses and stops at success', async () => {
  let attempts = 0;
  const pauses = [];
  const response = await sendFcmWithRetry(
    async () => new Response('', { status: ++attempts < 3 ? 503 : 200 }),
    3,
    async (milliseconds) => { pauses.push(milliseconds); },
  );
  assert.equal(response.status, 200);
  assert.equal(attempts, 3);
  assert.deepEqual(pauses, [250, 500]);
});

test('sendFcmWithRetry does not retry permanent responses', async () => {
  let attempts = 0;
  const pauses = [];
  const response = await sendFcmWithRetry(
    async () => new Response('', { status: ++attempts === 1 ? 403 : 200 }),
    3,
    async (milliseconds) => { pauses.push(milliseconds); },
  );
  assert.equal(response.status, 403);
  assert.equal(attempts, 1);
  assert.deepEqual(pauses, []);
});

test('sendFcmWithRetry retries network exceptions within its attempt bound', async () => {
  let attempts = 0;
  const pauses = [];
  const response = await sendFcmWithRetry(
    async () => {
      attempts += 1;
      if (attempts < 3) throw new Error('temporary network failure');
      return new Response('', { status: 200 });
    },
    3,
    async (milliseconds) => { pauses.push(milliseconds); },
  );
  assert.equal(response.status, 200);
  assert.equal(attempts, 3);
  assert.deepEqual(pauses, [250, 500]);
});
