package com.nectar.services;

import com.nectar.crypto.EcdsaSignatureService;
import com.nectar.persistence.DatabaseManager;
import com.nectar.repositories.TransferRepository;
import com.nectar.repositories.WalletRepository;
import com.nectar.testutil.TestDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.security.KeyPair;
import java.security.Signature;
import java.sql.Connection;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "NECTAR_TEST_DB_URL", matches = ".+")
class TransferServiceIntegrationTest {

    private static DatabaseManager databaseManager;
    private static AuthService authService;
    private static TransferService transferService;
    private static WalletService walletService;
    private static EcdsaSignatureService ecdsaService;

    @BeforeAll
    static void setUp() {
        databaseManager = TestDatabase.createManager();
        authService = new AuthService(databaseManager);
        transferService = new TransferService(databaseManager);
        walletService = new WalletService(databaseManager);
        ecdsaService = new EcdsaSignatureService();
    }

    @AfterAll
    static void tearDown() {
        if (databaseManager != null) {
            databaseManager.close();
        }
    }

    @Test
    void shouldExecuteSignedP2pTransferSuccessfully() throws Exception {
        String uid1 = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String uid2 = UUID.randomUUID().toString().replace("-", "").substring(0, 10);

        AuthService.AuthResult sender = authService.register("snd_" + uid1, uid1 + "@nectar.edu", "NectarSecure2026!".toCharArray());
        AuthService.AuthResult recipient = authService.register("rcp_" + uid2, uid2 + "@nectar.edu", "NectarSecure2026!".toCharArray());

        long senderId = sender.user().id();
        long recipientId = recipient.user().id();

        // Give sender 15 CHIX
        try (Connection conn = databaseManager.getConnection()) {
            WalletRepository walletRepo = new WalletRepository();
            walletRepo.updateBalances(conn, senderId, new BigDecimal("50000.00000000"), BigDecimal.ZERO, new BigDecimal("15.00000000"), BigDecimal.ZERO, 0);
            walletRepo.insertLedgerEntry(conn, UUID.randomUUID().toString(), "USER", senderId, "CHIX", "CREDIT", new BigDecimal("15.00000000"), "GRANT", "INIT_CHIX");
        }

        // Register ECDSA key for sender
        KeyPair keyPair = ecdsaService.generateKeyPair();
        String pubKeyBase64 = ecdsaService.encodePublicKey(keyPair.getPublic());
        transferService.registerSigningKey(senderId, "key_" + uid1, pubKeyBase64);

        // Prepare transfer: 5 CHIX
        BigDecimal amount = new BigDecimal("5.00000000");
        String nonce = "nonce_" + UUID.randomUUID();
        String idempotencyKey = "idemp_" + UUID.randomUUID();
        Instant expiresAt = Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);

        byte[] canonicalBytes = EcdsaSignatureService.buildCanonicalTransferPayload(
                "1.0", "NECTAR_P2P", "TRANSFER", senderId, recipientId, "CHIX", amount.toPlainString(), nonce, expiresAt.toString()
        );

        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(canonicalBytes);
        String signatureBase64 = Base64.getEncoder().encodeToString(signer.sign());

        // Execute transfer
        TransferRepository.P2pTransfer transfer = transferService.executeTransfer(
                senderId, recipient.user().username(), amount, nonce, signatureBase64, idempotencyKey, expiresAt
        );

        assertNotNull(transfer);
        assertEquals("COMPLETED", transfer.status());
        assertEquals(0, amount.compareTo(transfer.amount()));

        // Check sender wallet: 15 - 5 = 10 CHIX
        WalletRepository.Wallet senderWallet = walletService.getWallet(senderId);
        assertEquals(0, new BigDecimal("10.00000000").compareTo(senderWallet.availableCHIX()));

        // Check recipient wallet: 0 + 5 = 5 CHIX
        WalletRepository.Wallet recipientWallet = walletService.getWallet(recipientId);
        assertEquals(0, new BigDecimal("5.00000000").compareTo(recipientWallet.availableCHIX()));

        // Replay same request with same idempotency key (should return existing record without duplicate debit)
        TransferRepository.P2pTransfer replayed = transferService.executeTransfer(
                senderId, recipient.user().username(), amount, nonce, signatureBase64, idempotencyKey, expiresAt
        );
        assertEquals(transfer.id(), replayed.id());
        assertEquals(0, new BigDecimal("10.00000000").compareTo(walletService.getWallet(senderId).availableCHIX()));

        assertThrows(IllegalArgumentException.class, () ->
                transferService.executeTransfer(
                        senderId, recipient.user().username(), new BigDecimal("4.00000000"),
                        nonce, signatureBase64, idempotencyKey, expiresAt
                )
        );
        assertEquals(0, new BigDecimal("10.00000000").compareTo(walletService.getWallet(senderId).availableCHIX()));
    }

    @Test
    void shouldRejectTamperedSignature() throws Exception {
        String uid1 = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String uid2 = UUID.randomUUID().toString().replace("-", "").substring(0, 10);

        AuthService.AuthResult sender = authService.register("tam_s_" + uid1, uid1 + "@nectar.edu", "NectarSecure2026!".toCharArray());
        AuthService.AuthResult recipient = authService.register("tam_r_" + uid2, uid2 + "@nectar.edu", "NectarSecure2026!".toCharArray());

        long senderId = sender.user().id();

        KeyPair keyPair = ecdsaService.generateKeyPair();
        String pubKeyBase64 = ecdsaService.encodePublicKey(keyPair.getPublic());
        transferService.registerSigningKey(senderId, "key_" + uid1, pubKeyBase64);

        // Sign for 2 CHIX
        BigDecimal amount = new BigDecimal("2.00000000");
        String nonce = "nonce_" + UUID.randomUUID();
        Instant expiresAt = Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);

        byte[] canonicalBytes = EcdsaSignatureService.buildCanonicalTransferPayload(
                "1.0", "NECTAR_P2P", "TRANSFER", senderId, recipient.user().id(), "CHIX", amount.toPlainString(), nonce, expiresAt.toString()
        );

        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(canonicalBytes);
        String signatureBase64 = Base64.getEncoder().encodeToString(signer.sign());

        // Attempt transfer with altered amount (e.g. 5 CHIX instead of signed 2 CHIX)
        assertThrows(SecurityException.class, () ->
                transferService.executeTransfer(
                        senderId, recipient.user().username(), new BigDecimal("5.00000000"),
                        nonce, signatureBase64, "idemp_" + UUID.randomUUID(), expiresAt
                )
        );
    }
}
