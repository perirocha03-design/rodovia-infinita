package design.perirocha03.rodovia;

import android.app.Activity;
import android.content.res.AssetManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Rodovia infinita (Android): serves the bundled web game from the APK assets
 * over http://127.0.0.1 so fetch() of the .b64 model/texture files works
 * fully offline, then shows it in a fullscreen landscape WebView.
 * Tilt steering uses DeviceOrientation, which Chrome/WebView exposes on
 * localhost origins without a permission prompt on Android.
 */
public class MainActivity extends Activity {
    private WebView webView;
    private LocalServer server;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().setStatusBarColor(Color.BLACK);
            getWindow().setNavigationBarColor(Color.BLACK);
        }

        webView = new WebView(this);
        webView.setBackgroundColor(Color.rgb(11, 13, 16));
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        }
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient());
        setContentView(webView);
        applyImmersive();

        try {
            server = new LocalServer(getAssets());
            server.start();
            webView.loadUrl("http://127.0.0.1:" + server.getPort() + "/index.html");
        } catch (IOException e) {
            webView.loadData("<html><body style='background:#0b0d10;color:#fff;"
                    + "font-family:sans-serif;padding:24px'>Nao foi possivel iniciar "
                    + "o servidor local do jogo.</body></html>",
                    "text/html; charset=utf-8", "UTF-8");
        }
    }

    private void applyImmersive() {
        View decor = getWindow().getDecorView();
        int flags = View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            flags |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        }
        decor.setSystemUiVisibility(flags);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyImmersive();
        }
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
        }
        applyImmersive();
    }

    @Override
    protected void onDestroy() {
        if (server != null) {
            server.stop();
        }
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }

    /** Minimal static file server bound to loopback only. */
    static final class LocalServer {
        private final AssetManager assets;
        private final ServerSocket socket;
        private final ExecutorService pool = Executors.newCachedThreadPool();
        private volatile boolean running;

        LocalServer(AssetManager assets) throws IOException {
            this.assets = assets;
            this.socket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        }

        int getPort() {
            return socket.getLocalPort();
        }

        void start() {
            running = true;
            Thread accept = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (running) {
                        try {
                            final Socket client = socket.accept();
                            pool.execute(new Runnable() {
                                @Override
                                public void run() {
                                    handle(client);
                                }
                            });
                        } catch (IOException e) {
                            if (!running) {
                                return;
                            }
                        }
                    }
                }
            }, "rodovia-http");
            accept.setDaemon(true);
            accept.start();
        }

        void stop() {
            running = false;
            pool.shutdownNow();
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }

        private void handle(Socket client) {
            try {
                client.setSoTimeout(30000);
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                        new BufferedInputStream(client.getInputStream()),
                        StandardCharsets.ISO_8859_1));
                String requestLine = reader.readLine();
                if (requestLine == null) {
                    return;
                }
                // Drain headers.
                String line;
                while ((line = reader.readLine()) != null && line.length() > 0) {
                    // ignored
                }
                String[] parts = requestLine.split(" ");
                if (parts.length < 2) {
                    respond(client, 400, "Bad Request", "text/plain", null, false);
                    return;
                }
                String method = parts[0].toUpperCase(Locale.US);
                if (!method.equals("GET") && !method.equals("HEAD")) {
                    respond(client, 405, "Method Not Allowed", "text/plain", null, false);
                    return;
                }
                String path = parts[1];
                int q = path.indexOf('?');
                if (q >= 0) {
                    path = path.substring(0, q);
                }
                int hash = path.indexOf('#');
                if (hash >= 0) {
                    path = path.substring(0, hash);
                }
                path = URLDecoder.decode(path, "UTF-8");
                if (path.equals("/") || path.length() == 0) {
                    path = "/index.html";
                }
                // Path traversal guard: only plain relative asset paths.
                String assetPath = path.startsWith("/") ? path.substring(1) : path;
                if (assetPath.contains("..") || assetPath.contains("\\")
                        || assetPath.startsWith("/")) {
                    respond(client, 403, "Forbidden", "text/plain", null, false);
                    return;
                }
                InputStream in;
                try {
                    in = assets.open(assetPath, AssetManager.ACCESS_STREAMING);
                } catch (IOException e) {
                    respond(client, 404, "Not Found", "text/plain", null,
                            method.equals("HEAD"));
                    return;
                }
                respond(client, 200, "OK", mimeType(assetPath), in,
                        method.equals("HEAD"));
            } catch (IOException ignored) {
                // Client went away; nothing to do.
            } finally {
                try {
                    client.close();
                } catch (IOException ignored) {
                }
            }
        }

        private void respond(Socket client, int code, String reason, String mime,
                             InputStream body, boolean headOnly) throws IOException {
            OutputStream out = new BufferedOutputStream(client.getOutputStream());
            byte[] data = null;
            if (body != null) {
                // Assets are at most a few MB; buffering gives an exact
                // Content-Length (AssetInputStream.available() is unreliable).
                java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
                byte[] chunk = new byte[64 * 1024];
                int n;
                while ((n = body.read(chunk)) != -1) {
                    buffer.write(chunk, 0, n);
                }
                body.close();
                data = buffer.toByteArray();
            }
            StringBuilder head = new StringBuilder();
            head.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n");
            head.append("Content-Type: ").append(mime).append("\r\n");
            head.append("Content-Length: ").append(data == null ? 0 : data.length)
                    .append("\r\n");
            head.append("Cache-Control: no-cache\r\n");
            head.append("Connection: close\r\n\r\n");
            out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
            if (data != null && !headOnly) {
                out.write(data);
            }
            out.flush();
        }

        private String mimeType(String path) {
            String p = path.toLowerCase(Locale.US);
            if (p.endsWith(".html")) return "text/html; charset=utf-8";
            if (p.endsWith(".js")) return "text/javascript; charset=utf-8";
            if (p.endsWith(".css")) return "text/css; charset=utf-8";
            if (p.endsWith(".json") || p.endsWith(".webmanifest")) {
                return "application/manifest+json; charset=utf-8";
            }
            if (p.endsWith(".svg")) return "image/svg+xml";
            if (p.endsWith(".png")) return "image/png";
            if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
            if (p.endsWith(".b64") || p.contains(".b64.part")) {
                return "text/plain; charset=utf-8";
            }
            return "application/octet-stream";
        }
    }
}
