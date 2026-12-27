package cn.corndog.easytrans;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// 只监听 127.0.0.1 的极简 HTTP/1.1 服务（每个连接一个请求）
final class HttpServer {
    static final class Request {
        String method, path, query;
        Map<String, String> headers = new HashMap<>();
        byte[] body = new byte[0];

        String param(String name) {
            if (query == null) return null;
            for (String kv : query.split("&")) {
                int i = kv.indexOf('=');
                String k = i < 0 ? kv : kv.substring(0, i);
                if (k.equals(name)) return i < 0 ? "" : decode(kv.substring(i + 1));
            }
            return null;
        }
    }

    static final class Response {
        final int code;
        final String type;
        final byte[] body;

        Response(int code, String type, byte[] body) {
            this.code = code;
            this.type = type;
            this.body = body;
        }
    }

    interface Handler {
        Response handle(Request r) throws Exception;
    }

    private final int port;
    private final Handler handler;
    private final ExecutorService pool = Executors.newFixedThreadPool(6);
    private ServerSocket server;

    HttpServer(int port, Handler handler) {
        this.port = port;
        this.handler = handler;
    }

    void start() throws Exception {
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 32);
        Thread t = new Thread(() -> {
            while (!server.isClosed()) {
                try {
                    Socket s = server.accept();
                    pool.execute(() -> serve(s));
                } catch (Exception ignored) {
                }
            }
        }, "http-accept");
        t.setDaemon(true);
        t.start();
    }

    void stop() {
        try {
            server.close();
        } catch (Exception ignored) {
        }
        pool.shutdownNow();
    }

    private void serve(Socket s) {
        try (Socket sock = s) {
            sock.setSoTimeout(30000);
            InputStream in = new BufferedInputStream(sock.getInputStream());
            Request r = new Request();
            String line = readLine(in);
            if (line == null) return;
            String[] parts = line.split(" ");
            if (parts.length < 2) return;
            r.method = parts[0];
            String target = parts[1];
            int q = target.indexOf('?');
            r.path = decode(q < 0 ? target : target.substring(0, q));
            r.query = q < 0 ? null : target.substring(q + 1);
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int i = line.indexOf(':');
                if (i > 0) r.headers.put(line.substring(0, i).trim().toLowerCase(), line.substring(i + 1).trim());
            }
            int len = Sys.parseInt(r.headers.getOrDefault("content-length", "0"), 0);
            if (len > 0 && len <= 1 << 20) {
                byte[] b = new byte[len];
                int off = 0;
                while (off < len) {
                    int n = in.read(b, off, len - off);
                    if (n < 0) break;
                    off += n;
                }
                r.body = b;
            }
            Response resp;
            try {
                resp = handler.handle(r);
            } catch (Exception e) {
                resp = Api.json(500, Api.obj("error", String.valueOf(e)));
            }
            OutputStream out = sock.getOutputStream();
            String head = "HTTP/1.1 " + resp.code + " " + (resp.code < 400 ? "OK" : "Error") + "\r\n"
                    + "Content-Type: " + resp.type + "\r\n"
                    + "Content-Length: " + resp.body.length + "\r\n"
                    + "Cache-Control: no-store\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.UTF_8));
            if (!"HEAD".equals(r.method)) out.write(resp.body);
            out.flush();
        } catch (Exception ignored) {
        }
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 16384) return null;
        }
        if (c < 0 && b.size() == 0) return null;
        return b.toString("UTF-8");
    }

    static String decode(String s) {
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }
}
