package com.github.yanisderbikov.erroralert;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;

/** Поддельный Bot API на локальном порту: запоминает присланные формы. */
public class TelegramStub implements AutoCloseable {

    private final HttpServer server;
    private final BlockingQueue<Map<String, String>> requests = new LinkedBlockingQueue<>();
    private final BlockingQueue<String> paths = new LinkedBlockingQueue<>();
    private volatile IntSupplier status = () -> 200;
    private volatile String errorBody = "{\"ok\":false}";

    public TelegramStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            paths.add(exchange.getRequestURI().getPath());
            requests.add(parse(body));
            int code = status.getAsInt();
            byte[] response = (code == 200 ? "{\"ok\":true}" : errorBody).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(code, response.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(response);
            }
        });
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public Map<String, String> next() throws InterruptedException {
        return requests.poll(10, TimeUnit.SECONDS);
    }

    public Map<String, String> nextOrNull(long millis) throws InterruptedException {
        return requests.poll(millis, TimeUnit.MILLISECONDS);
    }

    public String nextPath() throws InterruptedException {
        return paths.poll(1, TimeUnit.SECONDS);
    }

    public void respondWith(IntSupplier status, String errorBody) {
        this.status = status;
        this.errorBody = errorBody;
    }

    private static Map<String, String> parse(String body) {
        Map<String, String> form = new HashMap<>();
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                form.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
        }
        return form;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
