package com.metashare.client;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.UUID;

/**
 * Test-only Android instrumentation. Uses two disposable keys and creates
 * no peer records. Run against an isolated signed test app on a real Android
 * provider; an OpenJDK/Robolectric pass cannot replace this check.
 */
public final class TLSKeyDigestProbe extends Instrumentation {
    @Override public void onCreate(Bundle options) {
        super.onCreate(options);
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        KeyStore store = null;
        String oldAlias = "metuxa.test.digest." + UUID.randomUUID();
        String newAlias = null;
        boolean passed = false;
        String phase = "open local test store";
        try {
            store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            phase = "generate SHA-256-only control";
            KeyPairGenerator control = KeyPairGenerator.getInstance("EC", "AndroidKeyStore");
            control.initialize(new KeyGenParameterSpec.Builder(oldAlias, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build());
            control.generateKeyPair();
            PrivateKey oldKey = (PrivateKey)store.getKey(oldAlias, null);
            PublicKey oldPub = store.getCertificate(oldAlias).getPublicKey();
            byte[] syntheticDigest = new byte[32];
            new SecureRandom().nextBytes(syntheticDigest);

            phase = "check control SHA-256";
            verifySignature("SHA256withECDSA", oldKey, oldPub, syntheticDigest);
            phase = "check control no-digest denial";
            try {
                verifySignature("NONEwithECDSA", oldKey, oldPub, syntheticDigest);
                throw new AssertionError("Control key unexpectedly signed");
            } catch (GeneralSecurityException expected) {
                // KeyStore must honor the absence of DIGEST_NONE.
            }
            if (!store.containsAlias(oldAlias)) throw new AssertionError("Control key was removed");
            // Optional metadata visibility is diagnostic, not proof of capability.
            try {
                result.putString("control_raw_metadata", AndroidPeerKeys.hasTlsDigest(oldKey) ? "yes" : "no");
            } catch (GeneralSecurityException | RuntimeException unavailable) {
                result.putString("control_raw_metadata", "unavailable");
            }

            phase = "generate candidate AndroidKeyStore identity";
            newAlias = AndroidPeerKeys.begin();
            TrustedChannel.Identity candidate = AndroidPeerKeys.byAlias(newAlias);
            String[] choices = candidate.getClientAliases("EC", null);
            if (choices == null || choices.length != 1) throw new AssertionError("Missing EC alias");
            PrivateKey candidateKey = candidate.getPrivateKey(choices[0]);
            X509Certificate[] chain = candidate.getCertificateChain(choices[0]);
            if (candidateKey == null || candidateKey.getEncoded() != null || chain == null || chain.length != 1)
                throw new AssertionError("Expected one certificate and opaque private key");

            phase = "check candidate raw TLS signing";
            verifySignature("NONEwithECDSA", candidateKey, chain[0].getPublicKey(), syntheticDigest);
            phase = "check candidate SHA-256 and leaf";
            verifySignature("SHA256withECDSA", candidateKey, chain[0].getPublicKey(), syntheticDigest);
            chain[0].verify(chain[0].getPublicKey());
            long now=System.currentTimeMillis();
            chain[0].checkValidity(new java.util.Date(now-100_000L));
            try {
                chain[0].checkValidity(new java.util.Date(now-360_000L));
                throw new AssertionError("Clock tolerance is unbounded");
            } catch (java.security.cert.CertificateNotYetValidException expected) {
                // More than five minutes of skew must still fail closed.
            }
            passed = true;
            phase = "SHA-256-only raw rejected; SHA-256 + NONE raw and hashed sign/verify passed";
        } catch (Exception | AssertionError failure) {
            // Do not expose aliases, signatures, traces, pins or provider data.
            result.putString("failure_type", failure.getClass().getSimpleName());
        } finally {
            try {
                if (newAlias != null) AndroidPeerKeys.discard(newAlias);
                if (store != null && store.containsAlias(oldAlias)) store.deleteEntry(oldAlias);
            } catch (Exception failure) {
                passed = false;
                phase = "could not clear test-only identities";
            }
            result.putString(passed ? "result" : "stopped_at", phase);
            finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
        }
    }

    private static void verifySignature(String algorithm, PrivateKey key, PublicKey publicKey, byte[] input)
            throws GeneralSecurityException {
        Signature signer = Signature.getInstance(algorithm);
        signer.initSign(key);
        signer.update(input);
        byte[] signature = signer.sign();
        Signature verifier = Signature.getInstance(algorithm);
        verifier.initVerify(publicKey);
        verifier.update(input);
        if (!verifier.verify(signature)) throw new AssertionError("Signature did not verify");
    }
}
