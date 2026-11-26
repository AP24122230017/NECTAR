package com.nectar.services;

import com.nectar.persistence.DatabaseManager;
import com.nectar.repositories.WalletRepository;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

public final class WalletService {

    private final DatabaseManager databaseManager;
    private final WalletRepository walletRepository;

    public record ReconciliationResult(
            boolean isBalanced,
            BigDecimal walletINRTotal,
            BigDecimal ledgerINRTotal,
            BigDecimal walletCHIXTotal,
            BigDecimal ledgerCHIXTotal
    ) {}

    public WalletService(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        this.walletRepository = new WalletRepository();
    }

    public WalletRepository.Wallet getWallet(long userId) throws SQLException {
        try (Connection connection = databaseManager.getConnection()) {
            return walletRepository.findByUserId(connection, userId)
                    .orElseThrow(() -> new IllegalArgumentException("Wallet not found for user: " + userId));
        }
    }

    public List<WalletRepository.LedgerEntry> getLedger(long userId) throws SQLException {
        try (Connection connection = databaseManager.getConnection()) {
            return walletRepository.findLedgerByUserId(connection, userId);
        }
    }

    public void reserveINR(Connection conn, long userId, BigDecimal amount) throws SQLException {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Reservation amount must be positive");
        }

        WalletRepository.Wallet wallet = walletRepository.lockWallet(conn, userId)
                .orElseThrow(() -> new IllegalArgumentException("Wallet not found: " + userId));

        if (wallet.availableINR().compareTo(amount) < 0) {
            throw new IllegalStateException("Insufficient available INR: " + wallet.availableINR() + ", required: " + amount);
        }

        BigDecimal newAvail = wallet.availableINR().subtract(amount);
        BigDecimal newRes = wallet.reservedINR().add(amount);

        boolean updated = walletRepository.updateBalances(
                conn, userId, newAvail, newRes, wallet.availableCHIX(), wallet.reservedCHIX(), wallet.version()
        );
        if (!updated) {
            throw new IllegalStateException("Concurrent modification detected on wallet: " + userId);
        }
    }

    public void releaseINR(Connection conn, long userId, BigDecimal amount) throws SQLException {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        WalletRepository.Wallet wallet = walletRepository.lockWallet(conn, userId)
                .orElseThrow(() -> new IllegalArgumentException("Wallet not found: " + userId));

        if (wallet.reservedINR().compareTo(amount) < 0) {
            throw new IllegalStateException("Cannot release more INR than currently reserved");
        }

        BigDecimal newAvail = wallet.availableINR().add(amount);
        BigDecimal newRes = wallet.reservedINR().subtract(amount);

        boolean updated = walletRepository.updateBalances(
                conn, userId, newAvail, newRes, wallet.availableCHIX(), wallet.reservedCHIX(), wallet.version()
        );
        if (!updated) {
            throw new IllegalStateException("Concurrent modification detected on wallet: " + userId);
        }
    }

    /**
     * Ensures the user's aggregate INR reservation covers all currently open BUY
     * obligations. Any shortfall is moved from available INR; funds reserved for
     * other orders are never borrowed. If the user cannot cover the shortfall,
     * the caller must not execute the trade.
     */
    public void ensureReservedINR(Connection conn, long userId, BigDecimal requiredTotal)
            throws SQLException {
        if (requiredTotal == null || requiredTotal.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Required INR reservation must be non-negative");
        }
        if (requiredTotal.compareTo(BigDecimal.ZERO) == 0) return;

        WalletRepository.Wallet wallet = walletRepository.lockWallet(conn, userId)
                .orElseThrow(() -> new IllegalArgumentException("Wallet not found: " + userId));
        BigDecimal shortfall = requiredTotal.subtract(wallet.reservedINR());
        if (shortfall.compareTo(BigDecimal.ZERO) <= 0) return;

        if (wallet.availableINR().compareTo(shortfall) < 0) {
            throw new IllegalStateException(
                    "BUY orders are under-reserved and available INR cannot cover the shortfall: "
                            + "available=" + wallet.availableINR() + ", shortfall=" + shortfall);
        }

        boolean updated = walletRepository.updateBalances(
                conn, userId,
                wallet.availableINR().subtract(shortfall),
                wallet.reservedINR().add(shortfall),
                wallet.availableCHIX(), wallet.reservedCHIX(), wallet.version());
        if (!updated) {
            throw new IllegalStateException("Concurrent modification detected on wallet: " + userId);
        }
    }

    public void reserveCHIX(Connection conn, long userId, BigDecimal amount) throws SQLException {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Reservation amount must be positive");
        }

        WalletRepository.Wallet wallet = walletRepository.lockWallet(conn, userId)
                .orElseThrow(() -> new IllegalArgumentException("Wallet not found: " + userId));

        if (wallet.availableCHIX().compareTo(amount) < 0) {
            throw new IllegalStateException("Insufficient available CHIX: " + wallet.availableCHIX() + ", required: " + amount);
        }

        BigDecimal newAvail = wallet.availableCHIX().subtract(amount);
        BigDecimal newRes = wallet.reservedCHIX().add(amount);

        boolean updated = walletRepository.updateBalances(
                conn, userId, wallet.availableINR(), wallet.reservedINR(), newAvail, newRes, wallet.version()
        );
        if (!updated) {
            throw new IllegalStateException("Concurrent modification detected on wallet: " + userId);
        }
    }

    public void releaseCHIX(Connection conn, long userId, BigDecimal amount) throws SQLException {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        WalletRepository.Wallet wallet = walletRepository.lockWallet(conn, userId)
                .orElseThrow(() -> new IllegalArgumentException("Wallet not found: " + userId));

        if (wallet.reservedCHIX().compareTo(amount) < 0) {
            throw new IllegalStateException("Cannot release more CHIX than currently reserved");
        }

        BigDecimal newAvail = wallet.availableCHIX().add(amount);
        BigDecimal newRes = wallet.reservedCHIX().subtract(amount);

        boolean updated = walletRepository.updateBalances(
                conn, userId, wallet.availableINR(), wallet.reservedINR(), newAvail, newRes, wallet.version()
        );
        if (!updated) {
            throw new IllegalStateException("Concurrent modification detected on wallet: " + userId);
        }
    }

    /**
     * Atomically settles trade between buyer and seller, adjusting balances and writing balanced double-entry ledger records.
     */
    public void settleTrade(
            Connection conn,
            long buyerId,
            long sellerId,
            BigDecimal tradePrice,
            BigDecimal tradeQty,
            long buyOrderId,
            long sellOrderId,
            BigDecimal reservedInrToConsume
    ) throws SQLException {

        if (buyerId == sellerId) {
            throw new IllegalArgumentException("Self-trading settlement is not permitted");
        }

        // Lock wallets in strict ascending order of user ID to prevent database deadlocks
        long firstId = Math.min(buyerId, sellerId);
        long secondId = Math.max(buyerId, sellerId);

        WalletRepository.Wallet firstWallet = walletRepository.lockWallet(conn, firstId)
                .orElseThrow(() -> new IllegalArgumentException("Wallet not found: " + firstId));
        WalletRepository.Wallet secondWallet = walletRepository.lockWallet(conn, secondId)
                .orElseThrow(() -> new IllegalArgumentException("Wallet not found: " + secondId));

        WalletRepository.Wallet buyerWallet = buyerId == firstId ? firstWallet : secondWallet;
        WalletRepository.Wallet sellerWallet = sellerId == firstId ? firstWallet : secondWallet;

        // INR is stored to 8 decimal places. Round the executed debit DOWN so
        // it can never exceed the CEILING-rounded reservation delta calculated
        // by MatchingEngine, including when an order is filled in several parts.
        // Buyer and seller ledger entries use this same exact settled amount.
        BigDecimal inrAmount = tradePrice.multiply(tradeQty)
                .setScale(8, java.math.RoundingMode.DOWN);

        if (reservedInrToConsume == null || reservedInrToConsume.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Reserved INR consumption must be non-negative");
        }
        if (reservedInrToConsume.compareTo(inrAmount) < 0) {
            throw new IllegalStateException(
                    "Reserved INR consumption is below execution amount: "
                            + reservedInrToConsume + " < " + inrAmount);
        }

        // Buyer adjustment. MatchingEngine supplies the reservation delta
        // between the CEILING-rounded obligation before and after this fill.
        // The execution debit is rounded DOWN to the same 8-decimal currency unit.
        if (buyerWallet.reservedINR().compareTo(reservedInrToConsume) < 0) {
            throw new IllegalStateException("Buyer has insufficient reserved INR: " + buyerWallet.reservedINR() + " < " + reservedInrToConsume);
        }

        BigDecimal buyerRefund = reservedInrToConsume.subtract(inrAmount).max(BigDecimal.ZERO); // Price improvement refund
        BigDecimal buyerNewAvailInr = buyerWallet.availableINR().add(buyerRefund);
        BigDecimal buyerNewResInr = buyerWallet.reservedINR().subtract(reservedInrToConsume);
        BigDecimal buyerNewAvailChix = buyerWallet.availableCHIX().add(tradeQty);

        // Seller adjustment
        if (sellerWallet.reservedCHIX().compareTo(tradeQty) < 0) {
            throw new IllegalStateException("Seller has insufficient reserved CHIX: " + sellerWallet.reservedCHIX() + " < " + tradeQty);
        }

        BigDecimal sellerNewAvailInr = sellerWallet.availableINR().add(inrAmount);
        BigDecimal sellerNewResChix = sellerWallet.reservedCHIX().subtract(tradeQty);

        // Update buyer wallet
        boolean buyerUpdated = walletRepository.updateBalances(
                conn, buyerId, buyerNewAvailInr, buyerNewResInr, buyerNewAvailChix, buyerWallet.reservedCHIX(), buyerWallet.version()
        );
        if (!buyerUpdated) {
            throw new IllegalStateException("Concurrent modification detected on buyer wallet: " + buyerId);
        }

        // Update seller wallet
        boolean sellerUpdated = walletRepository.updateBalances(
                conn, sellerId, sellerNewAvailInr, sellerWallet.reservedINR(), sellerWallet.availableCHIX(), sellerNewResChix, sellerWallet.version()
        );
        if (!sellerUpdated) {
            throw new IllegalStateException("Concurrent modification detected on seller wallet: " + sellerId);
        }

        // Insert double-entry ledger entries
        String txGroupId = UUID.randomUUID().toString();
        String tradeRef = "BUY:" + buyOrderId + "_SELL:" + sellOrderId;

        // 1. INR: Buyer DEBIT, Seller CREDIT
        walletRepository.insertLedgerEntry(conn, txGroupId, "USER", buyerId, "INR", "DEBIT", inrAmount, "TRADE_EXECUTION", tradeRef);
        walletRepository.insertLedgerEntry(conn, txGroupId, "USER", sellerId, "INR", "CREDIT", inrAmount, "TRADE_EXECUTION", tradeRef);

        // 2. CHIX: Seller DEBIT, Buyer CREDIT
        walletRepository.insertLedgerEntry(conn, txGroupId, "USER", sellerId, "CHIX", "DEBIT", tradeQty, "TRADE_EXECUTION", tradeRef);
        walletRepository.insertLedgerEntry(conn, txGroupId, "USER", buyerId, "CHIX", "CREDIT", tradeQty, "TRADE_EXECUTION", tradeRef);
    }

    public ReconciliationResult reconcile(long userId) throws SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            WalletRepository.Wallet wallet = walletRepository.findByUserId(conn, userId)
                    .orElseThrow(() -> new IllegalArgumentException("Wallet not found: " + userId));

            WalletRepository.LedgerTotals totals = walletRepository.calculateLedgerTotals(conn, userId);

            BigDecimal walletInrTotal = wallet.availableINR().add(wallet.reservedINR());
            BigDecimal walletChixTotal = wallet.availableCHIX().add(wallet.reservedCHIX());

            boolean inrMatch = walletInrTotal.compareTo(totals.netINR()) == 0;
            boolean chixMatch = walletChixTotal.compareTo(totals.netCHIX()) == 0;

            return new ReconciliationResult(
                    inrMatch && chixMatch,
                    walletInrTotal,
                    totals.netINR(),
                    walletChixTotal,
                    totals.netCHIX()
            );
        }
    }
}
