// The two paths the app calls, as a hosted project's gateway maps them.
import http from 'node:http';

const routes = [['/auth/v1', 55422], ['/rest/v1', 55421]];
http.createServer((request, response) => {
    const route = routes.find(([prefix]) => request.url.startsWith(prefix));
    if (!route || !request.headers.apikey) return response.writeHead(route ? 401 : 404).end();
    const [prefix, port] = route;
    const upstream = http.request(
        { host: '127.0.0.1', port, path: request.url.slice(prefix.length), method: request.method, headers: request.headers },
        (answer) => { response.writeHead(answer.statusCode, answer.headers); answer.pipe(response); },
    );
    upstream.on('error', () => response.writeHead(502).end());
    request.pipe(upstream);
}).listen(55420, '127.0.0.1');
