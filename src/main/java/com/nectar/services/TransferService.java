package com.nectar.services;

import com.nectar.crypto.EcdsaSignatureService;
import com.nectar.persistence.DatabaseManager;
import com.nectar.repositories.SigningKeyRepository;
import com.nectar.repositories.TransferRepository;
import com.nectar.repositories.UserRepository;
import com.nectar.repositories.WalletRepository;
import com.nectar.security.AuditLogService;
import com.nectar.security.SecurityEventService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class TransferService {

    private final DatabaseManager databaseManager;
    private final TransferRepository transferRepository;
    private final SigningKeyRepository signingKeyRepository;
    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final EcdsaSignatureService ecdsaService;
    private final AuditLogService auditLogService;
    private final SecurityEventService securityEventService;

    public record Recipient(long id, String username) {}

    public TransferService(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        this.transferRepository = new TransferRepository();
        this.signingKeyRepository = new SigningKeyRepository();
        this.userRepository = new UserRepository();
        this.walletRepository = new WalletRepository();
        this.ecdsaService = new EcdsaSignatureService();
        this.auditLogService = new AuditLogService(databaseManager);
        this.securityEventService = new SecurityEventService(databaseManager);
    }

    public Recipient resolveRecipient(long senderUserId, String recipientIdentifier) throws SQLException {
        if (recipientIdentifier == null || recipientIdentifier.isBlank()) {
            throw new IllegalArgumentException("Recipient username or email is required");
        }

        try (Connection conn = databaseManager.getConnection()) {
            UserRepository.User recipient = userRepository.findByUsernameOrEmail(
                            conn, recipientIdentifier.trim())
                    .orElseThrow(() -> new IllegalArgumentException("Recipient user not found"));
            if (recipient.id() == senderUserId) {
                throw new IllegalArgumentException("Sender and recipient cannot be the same user");
            }
            if (!"ACTIVE".equals(recipient.status())) {
                throw new IllegalStateException("Recipient account is not active");
            }
            return new Recipient(recipient.id(), recipient.username());
        }
    }

    public long registerSigningKey(long userId, String keyId, String publicKeyBase64) throws SQLException {
        if (keyId == null || keyId.isBlank() || publicKeyBase64 == null || publicKeyBase64.isBlank()) {
            throw new IllegalArgumentException("Key ID and public key are required");
        }

        // Validate public key format
        try {
            ecdsaService.decodePublicKey(publicKeyBase64);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid ECDSA P-256 public key (expected X.509 SPKI Base64): " + e.getMessage());
        }

        try (Connection conn = databaseManager.getConnection()) {
            long id = signingKeyRepository.registerKey(conn, userId, keyId.trim(), "ECDSA-P256", publicKeyBase64.trim());
            securityEventService.logSecurityEvent(
                    "SIGNING_KEY_REGISTERED",
                    userId,
                    "127.0.0.1",
                    "INFO",
                    UUID.randomUUID().toString(),
                    "{\"keyId\":\"" + keyId + "\"}"
            );
            return id;
        }
    }

    public Optional<SigningKeyRepository.SigningKey> getActiveSigningKey(long userId) throws SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            return signingKeyRepository.findActiveKeyByUserId(conn, userId);
        }
    }

    public List<TransferRepository.P2pTransfer> getUserTransfers(long userId, int limit) throws SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            return transferRepository.findTransfersByUserId(conn, userId, limit);
        }
    }

    public TransferRepository.P2pTransfer executeTransfer(
            long senderUserId,
            String recipientIdentifier,
            BigDecimal amount,
            String nonce,
            String base64Signature,
            String idempotencyKey,
            Instant expiresAt
    ) throws SQLException {

        if (recipientIdentifier == null || recipientIdentifier.isBlank()) {
            throw new IllegalArgumentException("Recipient username or email is required");
        }
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Transfer amount must be positive");
        }
        if (nonce == null || nonce.isBlank()) {
            throw new IllegalArgumentException("Cryptographic transaction nonce is required");
        }
        if (base64Signature == null || base64Signature.isBlank()) {
            throw new IllegalArgumentException("Digital ECDSA signature is required");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency key is required");
        }
        if (expiresAt == null || expiresAt.isBefore(Instant.now())) {
            throw new IllegalArgumentException("Transfer expiry timestamp is missing or has already expired");
        }

        BigDecimal roundedAmount;
        try {
            roundedAmount = amount.setScale(8, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Transfer amount supports at most 8 decimal places", e);
        }
        if (roundedAmount.precision() > 20) {
            throw new IllegalArgumentException("Transfer amount exceeds the supported range");
        }
        if (nonce.length() > 100 || idempotencyKey.length() > 100) {
            throw new IllegalArgumentException("Nonce and idempotency key must be at most 100 characters");
        }

        try (Connection conn = databaseManager.getConnection()) {
            Recipient recipient = resolveRecipient(senderUserId, recipientIdentifier);

            // An idempotency key may replay only the same transfer request.
            Optional<TransferRepository.P2pTransfer> existingOpt =
                    transferRepository.findByIdempotency(conn, senderUserId, idempotencyKey.trim());
            if (existingOpt.isPresent()) {
                TransferRepository.P2pTransfer existing = existingOpt.get();
                if (existing.recipientUserId() != recipient.id()
                        || existing.amount().compareTo(roundedAmount) != 0
                        || !existing.nonce().equals(nonce.trim())
                        || !existing.signature().equals(base64Signature.trim())
                        || !existing.expiresAt().equals(expiresAt)) {
                    throw new IllegalArgumentException(
                            "Idempotency key has already been used with a different transfer request");
                }
                return existing;
            }

            // 3. Retrieve sender's registered ECDSA public key
            Optional<SigningKeyRepository.SigningKey> keyOpt =
                    signingKeyRepository.findActiveKeyByUserId(conn, senderUserId);
            if (keyOpt.isEmpty()) {
                throw new SecurityException("Sender has no active signing key registered. Please register an ECDSA key first.");
            }
            String publicKey = keyOpt.get().publicKey();

            // 4. Verify canonical ECDSA signature
            String expiresAtIso = expiresAt.toString();
            boolean validSig = ecdsaService.verifyCanonicalTransfer(
                    publicKey,
                    "1.0",
                    "NECTAR_P2P",
                    "TRANSFER",
                    senderUserId,
                    recipient.id(),
                    "CHIX",
                    roundedAmount.toPlainString(),
                    nonce.trim(),
                    expiresAtIso,
                    base64Signature.trim()
            );

            if (!validSig) {
                securityEventService.logSecurityEvent(
                        "P2P_SIGNATURE_INVALID",
                        senderUserId,
                        "127.0.0.1",
                        "WARNING",
                        UUID.randomUUID().toString(),
                        "{\"nonce\":\"" + nonce + "\",\"recipientId\":" + recipient.id() + "}"
                );
                throw new SecurityException("Invalid digital signature for P2P transfer payload");
            }

            // 5. Atomic settlement in database transaction
            conn.setAutoCommit(false);
            try {
                long firstId = Math.min(senderUserId, recipient.id());
                long secondId = Math.max(senderUserId, recipient.id());

                WalletRepository.Wallet firstWallet = walletRepository.lockWallet(conn, firstId)
                        .orElseThrow(() -> new IllegalStateException("Wallet not found: " + firstId));
                WalletRepository.Wallet secondWallet = walletRepository.lockWallet(conn, secondId)
                        .orElseThrow(() -> new IllegalStateException("Wallet not found: " + secondId));

                WalletRepository.Wallet senderWallet = senderUserId == firstId ? firstWallet : secondWallet;
                WalletRepository.Wallet recipientWallet = recipient.id() == firstId ? firstWallet : secondWallet;

                if (senderWallet.availableCHIX().compareTo(roundedAmount) < 0) {
                    throw new IllegalStateException("Insufficient available CHIX. Available: " + senderWallet.availableCHIX() + ", required: " + roundedAmount);
                }

                // Balance updates
                BigDecimal senderNewAvail = senderWallet.availableCHIX().subtract(roundedAmount);
                BigDecimal recipientNewAvail = recipientWallet.availableCHIX().add(roundedAmount);

                boolean senderUpdated = walletRepository.updateBalances(
                        conn, senderUserId,
                        senderWallet.availableINR(), senderWallet.reservedINR(),
                        senderNewAvail, senderWallet.reservedCHIX(),
                        senderWallet.version()
                );

                boolean recipientUpdated = walletRepository.updateBalances(
                        conn, recipient.id(),
                        recipientWallet.availableINR(), recipientWallet.reservedINR(),
                        recipientNewAvail, recipientWallet.reservedCHIX(),
                        recipientWallet.version()
                );
                if (!senderUpdated || !recipientUpdated) {
                    throw new IllegalStateException("Concurrent wallet update detected during P2P transfer");
                }

                // Insert double-entry ledger entries
                String txGroupId = UUID.randomUUID().toString();
                String refId = "TRANSFER_" + nonce;
                walletRepository.insertLedgerEntry(conn, txGroupId, "USER", senderUserId, "CHIX", "DEBIT", roundedAmount, "P2P_TRANSFER", refId);
                walletRepository.insertLedgerEntry(conn, txGroupId, "USER", recipient.id(), "CHIX", "CREDIT", roundedAmount, "P2P_TRANSFER", refId);

                // Insert transfer record
                long transferId = transferRepository.createTransfer(
                        conn, senderUserId, recipient.id(), "CHIX", roundedAmount,
                        nonce.trim(), base64Signature.trim(), "COMPLETED", idempotencyKey.trim(), expiresAt
                );

                // Insert idempotency record
                String insertIdempSql = """
                        INSERT INTO idempotency_records (
                            user_id, operation, idempotency_key, request_hash, status, response_reference
                        ) VALUES (?, 'P2P_TRANSFER', ?, ?, 'COMPLETED', ?)
                        """;
                try (var stmt = conn.prepareStatement(insertIdempSql)) {
                    stmt.setLong(1, senderUserId);
                    stmt.setString(2, idempotencyKey.trim());
                    stmt.setString(3, transferRequestHash(
                            senderUserId, recipient.id(), roundedAmount, nonce.trim(), expiresAtIso));
                    stmt.setString(4, String.valueOf(transferId));
                    stmt.executeUpdate();
                }

                auditLogService.recordEvent(
                        conn,
                        "P2P_TRANSFER_COMPLETED",
                        senderUserId,
                        String.format("{\"transferId\":%d,\"recipientId\":%d,\"amount\":\"%s\"}", transferId, recipient.id(), roundedAmount.toPlainString())
                );

                conn.commit();

                return new TransferRepository.P2pTransfer(
                        transferId, senderUserId, recipient.id(),
                        "sender", recipient.username(), "CHIX", roundedAmount,
                        nonce, base64Signature, "COMPLETED", idempotencyKey, Instant.now(), expiresAt
                );

            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    private String transferRequestHash(
            long senderUserId,
            long recipientUserId,
            BigDecimal amount,
            String nonce,
            String expiresAt
    ) {
        byte[] canonicalPayload = EcdsaSignatureService.buildCanonicalTransferPayload(
                "1.0", "NECTAR_P2P", "TRANSFER", senderUserId,
                recipientUserId, "CHIX", amount.toPlainString(), nonce, expiresAt
        );
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonicalPayload));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
