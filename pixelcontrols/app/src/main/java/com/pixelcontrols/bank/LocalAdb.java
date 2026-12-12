package com.pixelcontrols.bank;

import android.content.Context;
import android.os.Build;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Date;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbStream;
import io.github.muntashirakon.adb.android.AdbMdns;
import android.sun.security.x509.AlgorithmId;
import android.sun.security.x509.CertificateAlgorithmId;
import android.sun.security.x509.CertificateExtensions;
import android.sun.security.x509.CertificateIssuerName;
import android.sun.security.x509.CertificateSerialNumber;
import android.sun.security.x509.CertificateSubjectName;
import android.sun.security.x509.CertificateValidity;
import android.sun.security.x509.CertificateVersion;
import android.sun.security.x509.CertificateX509Key;
import android.sun.security.x509.KeyIdentifier;
import android.sun.security.x509.PrivateKeyUsageExtension;
import android.sun.security.x509.SubjectKeyIdentifierExtension;
import android.sun.security.x509.X500Name;
import android.sun.security.x509.X509CertImpl;
import android.sun.security.x509.X509CertInfo;

/**
 * Pixel Controls' own connection to this phone's Wireless debugging (as LADB does), for Bank mode: paired once with
 * the 6-digit code, then each use connects to 127.0.0.1 for a few seconds and runs shell commands. The key stays in the
 * app's private files. Library: libadb-android (Apache-2.0).
 */
public final class LocalAdb extends AbsAdbConnectionManager {
    private static final String TAG = "BankAdb";
    private static LocalAdb instance;

    final Context ctx;
    private final PrivateKey key;
    private final Certificate cert;

    public static synchronized LocalAdb get(Context c) throws Exception {
        if (instance == null) instance = new LocalAdb(c.getApplicationContext());
        return instance;
    }

    private LocalAdb(Context c) throws Exception {
        ctx = c;
        setApi(Build.VERSION.SDK_INT);
        setTimeout(8, TimeUnit.SECONDS);
        File kf = new File(c.getFilesDir(), "adb_key.pk8"), cf = new File(c.getFilesDir(), "adb_cert.der");
        if (kf.exists() && cf.exists()) {
            key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(read(kf)));
            try (InputStream in = new FileInputStream(cf)) { cert = CertificateFactory.getInstance("X.509").generateCertificate(in); }
            return;
        }
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048, SecureRandom.getInstance("SHA1PRNG"));
        KeyPair pair = g.generateKeyPair();
        PublicKey pub = pair.getPublic();
        key = pair.getPrivate();
        String alg = "SHA512withRSA";
        Date from = new Date(), to = new Date(System.currentTimeMillis() + 3650L * 86_400_000L);
        CertificateExtensions ext = new CertificateExtensions();
        ext.set("SubjectKeyIdentifier", new SubjectKeyIdentifierExtension(new KeyIdentifier(pub).getIdentifier()));
        ext.set("PrivateKeyUsage", new PrivateKeyUsageExtension(from, to));
        X500Name name = new X500Name("CN=Pixel Controls");
        X509CertInfo info = new X509CertInfo();
        info.set("version", new CertificateVersion(2));
        info.set("serialNumber", new CertificateSerialNumber(new Random().nextInt() & Integer.MAX_VALUE));
        info.set("algorithmID", new CertificateAlgorithmId(AlgorithmId.get(alg)));
        info.set("subject", new CertificateSubjectName(name));
        info.set("key", new CertificateX509Key(pub));
        info.set("validity", new CertificateValidity(from, to));
        info.set("issuer", new CertificateIssuerName(name));
        info.set("extensions", ext);
        X509CertImpl x = new X509CertImpl(info);
        x.sign(key, alg);
        cert = x;
        try (FileOutputStream o = new FileOutputStream(kf)) { o.write(key.getEncoded()); }
        try (FileOutputStream o = new FileOutputStream(cf)) { o.write(cert.getEncoded()); }
    }

    @Override protected PrivateKey getPrivateKey() { return key; }
    @Override protected Certificate getCertificate() { return cert; }
    @Override protected String getDeviceName() { return "Pixel Controls"; }

    /** Finds the pairing port (Wireless debugging > Pair device with pairing code must be open) and pairs. */
    public boolean pairWithCode(Context c, String code) throws Exception {
        int port = discover(c, AdbMdns.SERVICE_TYPE_TLS_PAIRING, 10);
        if (port <= 0) throw new Exception("No pairing screen found: open Wireless debugging > Pair device with pairing code");
        return pair("127.0.0.1", port, code.trim());
    }

    /** Connects to this phone's Wireless debugging (must be on). */
    public boolean connectLocal(Context c) throws Exception {
        if (isConnected()) return true;
        int port = discover(c, AdbMdns.SERVICE_TYPE_TLS_CONNECT, 10);
        if (port <= 0) throw new Exception("Wireless debugging didn't start (is the phone on Wi-Fi?)");
        return connect("127.0.0.1", port);
    }

    static final String END = "__PC_END__";
    private static final java.util.concurrent.ExecutorService READER = java.util.concurrent.Executors.newCachedThreadPool();

    /** Runs one shell command (time limit 60 s). */
    public String shell(String cmd) throws Exception { return shell(cmd, 60); }

    /**
     * Runs one shell command and returns what it printed. Doesn't rely on Android closing the stream (that hung once
     * after "pm uninstall"): the command ends with a marker and reading stops there; a time limit backs it up.
     */
    public String shell(String cmd, int seconds) throws Exception {
        AdbStream s = openStream("shell:" + cmd + "; echo " + END);
        java.util.concurrent.Future<String> f = READER.submit(() -> {
            InputStream in = s.openInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.toString("UTF-8").contains(END)) break;
            }
            return out.toString("UTF-8");
        });
        try {
            String r = f.get(seconds, TimeUnit.SECONDS);
            r = r.replace(END, "").trim();
            Log.i(TAG, "$ " + cmd + " -> " + r.replace('\n', ' '));
            return r;
        } catch (java.util.concurrent.TimeoutException e) {
            f.cancel(true);
            throw new Exception("\"" + cmd + "\" didn't finish in " + seconds + " s");
        } finally {
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    private static int discover(Context c, String type, int seconds) throws InterruptedException {
        AtomicInteger port = new AtomicInteger(-1);
        CountDownLatch found = new CountDownLatch(1);
        AdbMdns m = new AdbMdns(c, type, (InetAddress host, int p) -> { if (p > 0) { port.set(p); found.countDown(); } });
        m.start();
        try { found.await(seconds, TimeUnit.SECONDS); } finally { m.stop(); }
        return port.get();
    }

    private static byte[] read(File f) throws java.io.IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toByteArray();
        }
    }
}
