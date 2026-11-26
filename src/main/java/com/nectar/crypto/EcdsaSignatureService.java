package com.nectar.crypto;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * ECDSA digital signature service using the NIST P-256 curve (secp256r1) and SHA-256.
 * Validates canonical P2P transaction payloads signed by client-held private keys.
 */
public final class EcdsaSignatureService {

    private static final String SIGNATURE_ALGORITHM = "SHA256withECDSA";
    private static final String KEY_ALGORITHM = "EC";
    private static final String CURVE_NAME = "secp256r1";

    public KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(KEY_ALGORITHM);
            generator.initialize(new ECGenParameterSpec(CURVE_NAME));
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to generate ECDSA P-256 key pair", e);
        }
    }

    public PublicKey decodePublicKey(String base64PublicKey) {
        try {
            byte[] keyBytes = Base64.getDecoder().decode(base64PublicKey.trim());
            KeyFactory keyFactory = KeyFactory.getInstance(KEY_ALGORITHM);
            return keyFactory.generatePublic(new X509EncodedKeySpec(keyBytes));
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid ECDSA P-256 public key format (expected X.509 SPKI Base64)", e);
        }
    }

    public String encodePublicKey(PublicKey publicKey) {
        return Base64.getEncoder().encodeToString(publicKey.getEncoded());
    }

    public boolean verifySignature(PublicKey publicKey, byte[] data, byte[] signatureBytes) {
        try {
            Signature signature = Signature.getInstance(SIGNATURE_ALGORITHM);
            signature.initVerify(publicKey);
            signature.update(data);
            return signature.verify(toDerSignature(signatureBytes));
        } catch (Exception e) {
            return false;
        }
    }

    private byte[] toDerSignature(byte[] signatureBytes) {
        if (signatureBytes.length != 64) {
            return signatureBytes;
        }

        byte[] r = derInteger(signatureBytes, 0);
        byte[] s = derInteger(signatureBytes, 32);
        int sequenceLength = 2 + r.length + 2 + s.length;
        byte[] der = new byte[2 + sequenceLength];
        int offset = 0;
        der[offset++] = 0x30;
        der[offset++] = (byte) sequenceLength;
        der[offset++] = 0x02;
        der[offset++] = (byte) r.length;
        System.arraycopy(r, 0, der, offset, r.length);
        offset += r.length;
        der[offset++] = 0x02;
        der[offset++] = (byte) s.length;
        System.arraycopy(s, 0, der, offset, s.length);
        return der;
    }

    private byte[] derInteger(byte[] rawSignature, int offset) {
        int firstNonZero = offset;
        while (firstNonZero < offset + 31 && rawSignature[firstNonZero] == 0) {
            firstNonZero++;
        }

        boolean needsPadding = (rawSignature[firstNonZero] & 0x80) != 0;
        int valueLength = offset + 32 - firstNonZero;
        byte[] integer = new byte[valueLength + (needsPadding ? 1 : 0)];
        System.arraycopy(rawSignature, firstNonZero, integer,
                needsPadding ? 1 : 0, valueLength);
        return integer;
    }

    public boolean verifyCanonicalTransfer(
            String base64PublicKey,
            String schemaVersion,
            String applicationDomain,
            String transactionType,
            long senderUserId,
            long recipientUserId,
            String assetCode,
            String amount,
            String nonce,
            String expiresAt,
            String base64Signature
    ) {
        try {
            PublicKey publicKey = decodePublicKey(base64PublicKey);
            byte[] signatureBytes = Base64.getDecoder().decode(base64Signature.trim());
            byte[] canonicalBytes = buildCanonicalTransferPayload(
                    schemaVersion,
                    applicationDomain,
                    transactionType,
                    senderUserId,
                    recipientUserId,
                    assetCode,
                    amount,
                    nonce,
                    expiresAt
            );
            return verifySignature(publicKey, canonicalBytes, signatureBytes);
        } catch (Exception e) {
            return false;
        }
    }

    public static byte[] buildCanonicalTransferPayload(
            String schemaVersion,
            String applicationDomain,
            String transactionType,
            long senderUserId,
            long recipientUserId,
            String assetCode,
            String amount,
            String nonce,
            String expiresAt
    ) {
        String canonical = String.format("%s|%s|%s|%d|%d|%s|%s|%s|%s",
                schemaVersion != null ? schemaVersion.trim() : "1.0",
                applicationDomain != null ? applicationDomain.trim() : "NECTAR_P2P",
                transactionType != null ? transactionType.trim() : "TRANSFER",
                senderUserId,
                recipientUserId,
                assetCode != null ? assetCode.trim().toUpperCase() : "CHIX",
                amount != null ? amount.trim() : "0",
                nonce != null ? nonce.trim() : "",
                expiresAt != null ? expiresAt.trim() : ""
        );
        return canonical.getBytes(StandardCharsets.UTF_8);
    }
}
