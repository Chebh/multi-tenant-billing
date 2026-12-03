'use strict';

const http = require('node:http');
const crypto = require('node:crypto');

function verifySignature(secret, header, body, nowSeconds = Math.floor(Date.now() / 1000)) {
  const match = /^t=(\d{1,16}),v1=([0-9a-f]{64})$/.exec(header || '');
  if (!match) return false;
  const timestamp = Number(match[1]);
  if (!Number.isSafeInteger(timestamp) || Math.abs(nowSeconds - timestamp) > 300) return false;
  const expected = crypto.createHmac('sha256', secret)
    .update(`${match[1]}.`, 'utf8').update(body).digest();
  return crypto.timingSafeEqual(expected, Buffer.from(match[2], 'hex'));
}

function createReceiver(secret) {
  if (!secret) throw new Error('WEBHOOK_SIGNING_SECRET is required');
  return http.createServer((request, response) => {
    if (request.method !== 'POST' || request.url !== '/webhook') {
      response.writeHead(404).end();
      return;
    }
    const chunks = [];
    let size = 0;
    request.on('data', chunk => {
      size += chunk.length;
      if (size > 65536) {
        request.destroy();
        return;
      }
      chunks.push(chunk);
    });
    request.on('end', () => {
      if (!verifySignature(secret, request.headers['x-billing-signature'], Buffer.concat(chunks))) {
        response.writeHead(401).end('Invalid or stale signature');
        return;
      }
      console.log(`Accepted event: ${request.headers['x-billing-event'] || '(unknown)'}`);
      response.writeHead(204).end();
    });
  });
}

if (require.main === module) {
  const port = Number(process.env.WEBHOOK_RECEIVER_PORT || 8089);
  createReceiver(process.env.WEBHOOK_SIGNING_SECRET).listen(port, '127.0.0.1', () => {
    console.log(`Listening on 127.0.0.1:${port}/webhook`);
  });
}

module.exports = { createReceiver, verifySignature };
