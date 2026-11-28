package com.jasper.hop;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * HTTPS that works on Android 4.1: TLS comes from the bundled Conscrypt
 * (BoringSSL), and certificates are checked against the phone's own store
 * first, then against root certificates shipped in res/raw/roots.pem (the
 * phone's 2013 store is missing newer roots).
 */
final class Net {
    private static SSLSocketFactory factory;

    static final class HttpResult {
        final int code;
        final String body;
        HttpResult(int code, String body) { this.code = code; this.body = body; }
    }

    static HttpResult get(Context c, String url) throws Exception {
        Raw r = fetch(c, url, "application/json");
        return new HttpResult(r.code, new String(r.bytes, "UTF-8"));
    }

    /** Raw bytes, e.g. a map tile image. Throws unless HTTP 200. */
    static byte[] getBytes(Context c, String url) throws Exception {
        Raw r = fetch(c, url, "*/*");
        if (r.code != 200) throw new IOException("HTTP " + r.code);
        return r.bytes;
    }

    private static final class Raw {
        final int code;
        final byte[] bytes;
        Raw(int code, byte[] bytes) { this.code = code; this.bytes = bytes; }
    }

    private static Raw fetch(Context c, String url, String accept) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        if (conn instanceof HttpsURLConnection) {
            ((HttpsURLConnection) conn).setSSLSocketFactory(factory(c));
        }
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("Accept", accept);
        conn.setRequestProperty("User-Agent", "Hop/1.0 (personal London transit app; Android)");
        try {
            int code = conn.getResponseCode();
            InputStream in = code < 400 ? conn.getInputStream() : conn.getErrorStream();
            byte[] body = in == null ? new byte[0] : readAll(in);
            return new Raw(code, body);
        } finally {
            conn.disconnect();
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(32 * 1024);
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    static synchronized SSLSocketFactory factory(Context c) throws Exception {
        if (factory != null) return factory;
        X509TrustManager system = trustManager(null);
        X509TrustManager bundled = trustManager(bundledRoots(c));
        TrustManager[] tms = { new EitherTrustManager(system, bundled) };
        SSLContext ctx = HopApp.conscrypt != null
                ? SSLContext.getInstance("TLS", HopApp.conscrypt)
                : SSLContext.getInstance("TLS");
        ctx.init(null, tms, null);
        factory = new ModernProtocols(ctx.getSocketFactory());
        return factory;
    }

    private static KeyStore bundledRoots(Context c) throws Exception {
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        InputStream in = c.getResources().openRawResource(R.raw.roots);
        try {
            Collection<? extends java.security.cert.Certificate> certs =
                    CertificateFactory.getInstance("X.509").generateCertificates(in);
            int i = 0;
            for (java.security.cert.Certificate cert : certs) ks.setCertificateEntry("root" + (i++), cert);
        } finally {
            in.close();
        }
        return ks;
    }

    private static X509TrustManager trustManager(KeyStore ks) throws Exception {
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        for (TrustManager tm : tmf.getTrustManagers()) {
            if (tm instanceof X509TrustManager) return (X509TrustManager) tm;
        }
        throw new IllegalStateException("No X509TrustManager");
    }

    /** Trusts a chain if either the phone's store or the bundled roots do. */
    private static final class EitherTrustManager implements X509TrustManager {
        private final X509TrustManager a, b;
        EitherTrustManager(X509TrustManager a, X509TrustManager b) { this.a = a; this.b = b; }

        @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            a.checkClientTrusted(chain, authType);
        }

        @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            try {
                a.checkServerTrusted(chain, authType);
            } catch (CertificateException first) {
                try {
                    b.checkServerTrusted(chain, authType);
                } catch (CertificateException second) {
                    throw first;
                }
            }
        }

        @Override public X509Certificate[] getAcceptedIssuers() {
            X509Certificate[] x = a.getAcceptedIssuers(), y = b.getAcceptedIssuers();
            X509Certificate[] all = new X509Certificate[x.length + y.length];
            System.arraycopy(x, 0, all, 0, x.length);
            System.arraycopy(y, 0, all, x.length, y.length);
            return all;
        }
    }

    /** Makes sure only TLS 1.2 / 1.3 are offered, never the old fallbacks. */
    private static final class ModernProtocols extends SSLSocketFactory {
        private final SSLSocketFactory d;
        ModernProtocols(SSLSocketFactory d) { this.d = d; }

        private Socket fix(Socket s) {
            if (s instanceof SSLSocket) {
                SSLSocket ssl = (SSLSocket) s;
                List<String> want = new ArrayList<>();
                for (String p : ssl.getSupportedProtocols()) {
                    if (p.equals("TLSv1.2") || p.equals("TLSv1.3")) want.add(p);
                }
                if (!want.isEmpty()) ssl.setEnabledProtocols(want.toArray(new String[0]));
            }
            return s;
        }

        @Override public String[] getDefaultCipherSuites() { return d.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return d.getSupportedCipherSuites(); }
        @Override public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException { return fix(d.createSocket(s, host, port, autoClose)); }
        @Override public Socket createSocket() throws IOException { return fix(d.createSocket()); }
        @Override public Socket createSocket(String host, int port) throws IOException { return fix(d.createSocket(host, port)); }
        @Override public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException { return fix(d.createSocket(host, port, localHost, localPort)); }
        @Override public Socket createSocket(InetAddress host, int port) throws IOException { return fix(d.createSocket(host, port)); }
        @Override public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException { return fix(d.createSocket(address, port, localAddress, localPort)); }
    }

    private Net() {}
}
