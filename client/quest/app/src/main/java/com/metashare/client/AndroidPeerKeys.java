package com.metashare.client;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Date;
import javax.security.auth.x500.X500Principal;

/** Names or IP addresses are never keys. No imported v1 token can create or
 * repair a trust record. Deleting the private handle invalidates all its hints. */
final class AndroidPeerKeys {
    private AndroidPeerKeys() {}
    private static final String PREFIX="metuxa.trust.v2.";
    private static final String PROVIDER="AndroidKeyStore";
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
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setCertificateSubject(new X500Principal("CN=Metuxa headset"))
                .setCertificateSerialNumber(new BigInteger(120,rng).add(BigInteger.ONE))
                .setCertificateNotBefore(new Date(now-60_000L))
                .setCertificateNotAfter(new Date(now+5L*365*86_400_000L)).build());
        generator.generateKeyPair();
        return alias;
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
    /** Transport must be disconnected before calling. A corrupt or missing
     * identity is never regenerated. */
    static synchronized void forget(Context context,String host) throws GeneralSecurityException,IOException {
        AtomicFile old=record(context,host);
        String alias=alias(context,host);
        discard(alias);
        old.delete();
    }
}
