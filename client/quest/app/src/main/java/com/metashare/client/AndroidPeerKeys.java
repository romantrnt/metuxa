package com.metashare.client;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyInfo;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Date;
import javax.security.auth.x500.X500Principal;

/** Names or IP addresses are never keys. No imported v1 token can create or
 * repair a trust record. Deleting the private handle invalidates all its hints. */
final class AndroidPeerKeys {
    private AndroidPeerKeys() {}
    private static final String PREFIX="metuxa.trust.v2.";
    private static final String PROVIDER="AndroidKeyStore";
    private static final long CERT_CLOCK_SKEW_MS=5*60_000L;
    private static KeyStore store() throws GeneralSecurityException,IOException {
        KeyStore store=KeyStore.getInstance(PROVIDER);
        store.load(null);
        return store;
    }
    private static AtomicFile record(Context context,String host) throws IOException {
        if(host==null || !host.matches("[a-f0-9]{64}")) throw new IOException("Unknown PC");
        return new AtomicFile(new File(context.getNoBackupFilesDir(), PREFIX+host));
    }
    private static String checkedAlias(String alias) throws IOException {
        if(alias==null || !alias.matches("metuxa\\.trust\\.v2\\.[0-9a-f]{32}")) throw new IOException("Missing identity");
        return alias;
    }
    static synchronized String begin() throws GeneralSecurityException,IOException {
        SecureRandom rng=new SecureRandom();
        byte[] random=new byte[16]; rng.nextBytes(random);
        String alias=PREFIX+PairingCode.hex(random);
        if(store().containsAlias(alias)) throw new GeneralSecurityException("Identity collision");
        KeyPairGenerator generator=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,PROVIDER);
        long now=System.currentTimeMillis();
        generator.initialize(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                // TLS hashes CertificateVerify before delegating ECDSA signing
                // to the opaque AndroidKeyStore key. Keep SHA-256 for its X.509 leaf.
                .setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_NONE)
                .setCertificateSubject(new X500Principal("CN=Metuxa headset"))
                .setCertificateSerialNumber(new BigInteger(120,rng).add(BigInteger.ONE))
                .setCertificateNotBefore(new Date(now-CERT_CLOCK_SKEW_MS))
                .setCertificateNotAfter(new Date(now+5L*365*86_400_000L)).build());
        try {
            KeyPair generated=generator.generateKeyPair();
            // Provider capability matters, not whether optional KeyInfo metadata is readable.
            checkTlsSigning(generated,rng);
            return alias;
        } catch(GeneralSecurityException | RuntimeException failed) {
            // The caller has not received this alias. Never touch other keys
            // or trust records if generation or the local TLS preflight fails.
            try { discard(alias); }
            catch(GeneralSecurityException | IOException | RuntimeException cleanup) { failed.addSuppressed(cleanup); }
            throw failed;
        }
    }
    private static void checkTlsSigning(KeyPair key,SecureRandom rng) throws GeneralSecurityException {
        byte[] digest=new byte[32];
        rng.nextBytes(digest); // Local test only, never peer-supplied or exported.
        Signature signer=Signature.getInstance("NONEwithECDSA");
        signer.initSign(key.getPrivate());
        signer.update(digest);
        byte[] signed=signer.sign();
        Signature verifier=Signature.getInstance("NONEwithECDSA");
        verifier.initVerify(key.getPublic());
        verifier.update(digest);
        if(!verifier.verify(signed)) throw new GeneralSecurityException("Headset TLS signature could not be verified");
    }
    static boolean hasTlsDigest(PrivateKey key) throws GeneralSecurityException {
        if(key==null) throw new GeneralSecurityException("Headset identity missing. Pair again.");
        KeyInfo info=KeyFactory.getInstance(KeyProperties.KEY_ALGORITHM_EC,PROVIDER).getKeySpec(key,KeyInfo.class);
        return Arrays.asList(info.getDigests()).contains(KeyProperties.DIGEST_NONE);
    }
    /** Diagnostic only, after a failed TLS handshake. A working stored identity
     * is never rejected merely because it predates the new digest capability. */
    static synchronized boolean hasLegacyDigestOnly(Context context,String host) throws GeneralSecurityException,IOException {
        String alias=alias(context,host);
        return !hasTlsDigest((PrivateKey)store().getKey(alias,null));
    }
    static synchronized TrustedChannel.Identity byAlias(String alias) throws GeneralSecurityException,IOException {
        checkedAlias(alias);
        KeyStore keystore=store();
        if(!keystore.isKeyEntry(alias)) throw new GeneralSecurityException("Headset identity missing. Pair again.");
        return new TrustedChannel.Identity((PrivateKey)keystore.getKey(alias,null),(X509Certificate)keystore.getCertificate(alias));
    }
    private static String alias(Context context,String host) throws IOException,GeneralSecurityException {
        String[] fields=new String(record(context,host).readFully(),StandardCharsets.US_ASCII).split("\n",-1);
        if(fields.length!=3 || !host.equals(fields[0]) || !fields[2].matches("[0-9a-f]{64}") ||
                !byAlias(fields[1]).pin().equals(fields[2])) throw new GeneralSecurityException("Lost pairing. Pair again.");
        return checkedAlias(fields[1]);
    }
    static synchronized TrustedChannel.Identity load(Context context,String host) throws GeneralSecurityException,IOException {
        return byAlias(alias(context,host));
    }
    /** Call only after both local confirmations and PAIRED2. Do not replace a
     * previous record silently; require an explicit local Forget beforehand. */
    static synchronized void commit(Context context,String host,String alias) throws GeneralSecurityException,IOException {
        AtomicFile file=record(context,host);
        if(file.getBaseFile().exists()) throw new IOException("This PC is already remembered");
        String entry=host+"\n"+checkedAlias(alias)+"\n"+byAlias(alias).pin();
        FileOutputStream out=file.startWrite();
        try {
            out.write(entry.getBytes(StandardCharsets.US_ASCII));
            out.getFD().sync();
            file.finishWrite(out);
        } catch(IOException error) { file.failWrite(out); throw error; }
        if(!alias(context,host).equals(alias)) throw new IOException("Pairing was not saved");
    }
    static synchronized void discard(String alias) throws GeneralSecurityException,IOException {
        store().deleteEntry(checkedAlias(alias));
    }
    static synchronized boolean contains(Context context,String host) throws IOException {
        return record(context,host).getBaseFile().exists();
    }
    static synchronized java.util.List<String> hosts(Context context) throws IOException {
        String[] entries=context.getNoBackupFilesDir().list();
        if(entries==null) throw new IOException("Device list unavailable");
        java.util.List<String> pins=new java.util.ArrayList<>();
        for(String entry:entries) {
            if(entry.startsWith(PREFIX) && entry.substring(PREFIX.length()).matches("[a-f0-9]{64}"))
                pins.add(entry.substring(PREFIX.length()));
        }
        java.util.Collections.sort(pins);
        return pins;
    }
    /** Transport must be disconnected before calling. A corrupt or missing
     * identity is never regenerated. */
    static synchronized void forget(Context context,String host) throws GeneralSecurityException,IOException {
        AtomicFile old=record(context,host);
        // A missing or expired key must not make a dead PC permanent. Never
        // delete a different functioning identity based on a corrupt record.
        String[] fields=new String(old.readFully(),StandardCharsets.US_ASCII).split("\n",-1);
        if(fields.length==3 && host.equals(fields[0]) &&
                fields[1].matches("metuxa\\.trust\\.v2\\.[0-9a-f]{32}") && fields[2].matches("[a-f0-9]{64}")) {
            KeyStore keystore=store();
            java.security.cert.Certificate cert=keystore.getCertificate(fields[1]);
            if(cert!=null && fields[2].equals(PairingCode.hex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(cert.getPublicKey().getEncoded())))) discard(fields[1]);
        }
        old.delete();
        if(old.getBaseFile().exists()) throw new IOException("Pairing not removed");
    }
}
