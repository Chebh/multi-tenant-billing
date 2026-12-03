'use strict';

const { test } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const http = require('node:http');
const { createReceiver, verifySignature } = require('./webhook-receiver');

function signature(secret, timestamp, body) {
  const digest = crypto.createHmac('sha256', secret)
    .update(`${timestamp}.`).update(body).digest('hex');
  return `t=${timestamp},v1=${digest}`;
}

test('receiver validates bytes, signature and freshness', () => {
  const body = Buffer.from('{"id":"evt_1"}');
  const now = 1700000000;
  const header = signature('secret', now, body);
  assert.equal(verifySignature('secret', header, body, now), true);
  assert.equal(verifySignature('secret', header, body, now + 301), false);
  assert.equal(verifySignature('secret', header, body, now - 301), false);
  assert.equal(verifySignature('secret', header, Buffer.from('{}'), now), false);
  assert.equal(verifySignature('other', header, body, now), false);
  assert.equal(verifySignature('secret', 'invalid', body, now), false);
});

test('receiver accepts a signed HTTP request and rejects a tampered body', async () => {
  const server = createReceiver('secret');
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  try {
    const body = Buffer.from('{"event":"dunning.started"}');
    const header = signature('secret', Math.floor(Date.now() / 1000), body);
    async function send(payload) {
      return new Promise((resolve, reject) => {
        const request = http.request({
          host: '127.0.0.1', port: server.address().port, path: '/webhook', method: 'POST',
          headers: { 'X-Billing-Signature': header, 'X-Billing-Event': 'dunning.started' }
        }, response => { response.resume(); response.on('end', () => resolve(response.statusCode)); });
        request.on('error', reject);
        request.end(payload);
      });
    }
    assert.equal(await send(body), 204);
    assert.equal(await send(Buffer.from('{}')), 401);
  } finally {
    await new Promise((resolve, reject) => server.close(error => error ? reject(error) : resolve()));
  }
});
