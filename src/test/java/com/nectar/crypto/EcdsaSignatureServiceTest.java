package com.nectar.crypto;

import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.Signature;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class EcdsaSignatureServiceTest {

    private final EcdsaSignatureService ecdsaService = new EcdsaSignatureService();

    @Test
    void shouldGenerateKeyPairAndVerifyCanonicalTransfer() throws Exception {
        KeyPair keyPair = ecdsaService.generateKeyPair();
        String base64PublicKey = ecdsaService.encodePublicKey(keyPair.getPublic());

        String schemaVersion = "1.0";
        String domain = "NECTAR_P2P";
        String txType = "TRANSFER";
        long senderId = 100;
        long recipientId = 200;
        String asset = "CHIX";
        String amount = "25.50000000";
        String nonce = "nonce_123456";
        String expiresAt = "2026-12-31T23:59:59Z";

        byte[] canonicalBytes = EcdsaSignatureService.buildCanonicalTransferPayload(
                schemaVersion, domain, txType, senderId, recipientId, asset, amount, nonce, expiresAt
        );

        // Sign with private key
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(canonicalBytes);
        byte[] sigBytes = signer.sign();
        String base64Signature = Base64.getEncoder().encodeToString(sigBytes);

        // Verify using service
        boolean valid = ecdsaService.verifyCanonicalTransfer(
                base64PublicKey, schemaVersion, domain, txType, senderId, recipientId,
                asset, amount, nonce, expiresAt, base64Signature
        );

        assertTrue(valid, "Valid signature over canonical payload should verify successfully");
    }

    @Test
    void shouldVerifyWebCryptoRawP1363Signature() throws Exception {
        KeyPair keyPair = ecdsaService.generateKeyPair();
        String base64PublicKey = ecdsaService.encodePublicKey(keyPair.getPublic());
        byte[] canonicalBytes = EcdsaSignatureService.buildCanonicalTransferPayload(
                "1.0", "NECTAR_P2P", "TRANSFER", 100, 200,
                "CHIX", "25.50000000", "nonce_123456", "2026-12-31T23:59:59Z"
        );

        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(canonicalBytes);
        byte[] p1363Signature = derToP1363(signer.sign());

        assertTrue(ecdsaService.verifyCanonicalTransfer(
                base64PublicKey, "1.0", "NECTAR_P2P", "TRANSFER", 100, 200,
                "CHIX", "25.50000000", "nonce_123456", "2026-12-31T23:59:59Z",
                Base64.getEncoder().encodeToString(p1363Signature)
        ));
    }

    @Test
    void shouldRejectTamperedTransferPayload() throws Exception {
        KeyPair keyPair = ecdsaService.generateKeyPair();
        String base64PublicKey = ecdsaService.encodePublicKey(keyPair.getPublic());

        byte[] canonicalBytes = EcdsaSignatureService.buildCanonicalTransferPayload(
                "1.0", "NECTAR_P2P", "TRANSFER", 100, 200, "CHIX", "10.00000000", "nonce1", "2026-12-31"
        );

        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(canonicalBytes);
        String base64Signature = Base64.getEncoder().encodeToString(signer.sign());

        // Tamper with recipientId (attempt to divert funds)
        boolean tamperedRecipient = ecdsaService.verifyCanonicalTransfer(
                base64PublicKey, "1.0", "NECTAR_P2P", "TRANSFER", 100, 999,
                "CHIX", "10.00000000", "nonce1", "2026-12-31", base64Signature
        );
        assertFalse(tamperedRecipient, "Tampered recipient must fail verification");

        // Tamper with amount (attempt to inflate transfer)
        boolean tamperedAmount = ecdsaService.verifyCanonicalTransfer(
                base64PublicKey, "1.0", "NECTAR_P2P", "TRANSFER", 100, 200,
                "CHIX", "100.00000000", "nonce1", "2026-12-31", base64Signature
        );
        assertFalse(tamperedAmount, "Tampered amount must fail verification");
    }

    private byte[] derToP1363(byte[] derSignature) {
        byte[] rawSignature = new byte[64];
        int offset = 2;
        int rLength = derSignature[offset + 1] & 0xff;
        byte[] r = unsignedInteger(derSignature, offset + 2, rLength);
        offset += 2 + rLength;
        int sLength = derSignature[offset + 1] & 0xff;
        byte[] s = unsignedInteger(derSignature, offset + 2, sLength);

        System.arraycopy(r, 0, rawSignature, 32 - r.length, r.length);
        System.arraycopy(s, 0, rawSignature, 64 - s.length, s.length);
        return rawSignature;
    }

    private byte[] unsignedInteger(byte[] derSignature, int offset, int length) {
        if (derSignature[offset] == 0) {
            offset++;
            length--;
        }
        return java.util.Arrays.copyOfRange(derSignature, offset, offset + length);
    }
}
