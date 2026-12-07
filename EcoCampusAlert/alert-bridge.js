const http = require('http');

let alerts = [];

const server = http.createServer((req, res) => {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type');

  if (req.method === 'OPTIONS') {
    res.writeHead(204);
    return res.end();
  }

  // Java backend posts new booking alerts here
  if (req.method === 'POST' && req.url === '/alert') {
    let body = '';
    req.on('data', chunk => (body += chunk));
    req.on('end', () => {
      try {
        const alert = JSON.parse(body);
        alert.id = Date.now().toString();
        alert.time = new Date().toLocaleTimeString();
        alerts.unshift(alert);
        console.log('📱 Alert received from Java:', alert.title);
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ status: 'ok' }));
      } catch (e) {
        res.writeHead(400);
        res.end('Invalid JSON');
      }
    });
    return;
  }

  // Expo Go app polls this endpoint every 2 seconds
  if (req.method === 'GET' && req.url === '/alerts') {
    res.writeHead(200, { 'Content-Type': 'application/json' });
    return res.end(JSON.stringify(alerts));
  }

  res.writeHead(404);
  res.end();
});

server.listen(4000, '0.0.0.0', () => {
  console.log('✅ EcoCAMPUS Mobile Alert Bridge running on port 4000');
});