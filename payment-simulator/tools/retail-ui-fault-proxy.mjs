import http from 'node:http';

// Chỉ dùng cho nghiệm thu UI local với dữ liệu giả; không ghi token/body/bản tin.
// lost-response: backend nhận request nhưng UI không nhận HTTP response.
// missing-request: request đầu không tới backend, để kiểm tra resolve 404 và khép khóa.
const [mode = 'lost-response', portText = '18082'] = process.argv.slice(2);
const port = Number(portText);
if (!['lost-response', 'missing-request'].includes(mode) || !Number.isInteger(port) || port < 1024 || port > 65535) {
  throw new Error('Usage: node tools/retail-ui-fault-proxy.mjs lost-response|missing-request PORT');
}
let injected = false;
const server = http.createServer((request, response) => {
  const inject = !injected && request.method === 'POST' && request.url === '/api/v1/executions';
  if (inject) injected = true;
  if (inject && mode === 'missing-request') {
    request.resume();
    request.on('end', () => {
      console.log('FAULT missing-request: first create was not forwarded');
      response.writeHead(503, { 'Content-Type': 'application/json' });
      response.end(JSON.stringify({ message: 'Acceptance gateway: request not forwarded' }));
    });
    return;
  }
  const upstream = http.request({
    hostname: '127.0.0.1', port: 18081, path: request.url, method: request.method,
    headers: { ...request.headers, host: '127.0.0.1:18081' },
  }, (incoming) => {
    if (inject) {
      incoming.resume();
      incoming.on('end', () => {
        console.log(`FAULT lost-response: upstream HTTP ${incoming.statusCode}; response withheld`);
        // Trả lỗi gateway thay vì đóng socket để trình duyệt không tự thử lại HTTP POST.
        response.writeHead(504, { 'Content-Type': 'application/json' });
        response.end(JSON.stringify({ message: 'Acceptance gateway: backend response withheld' }));
      });
    } else {
      response.writeHead(incoming.statusCode, incoming.headers);
      incoming.pipe(response);
    }
  });
  upstream.on('error', () => {
    if (!response.headersSent) response.writeHead(502);
    response.end('Acceptance upstream unavailable');
  });
  request.pipe(upstream);
});
server.listen(port, '127.0.0.1', () => console.log(`Retail UI acceptance proxy: http://127.0.0.1:${port}, mode=${mode}, upstream=18081`));
