package com.mapledger.app.data

/**
 * Pure ledger rewrite rules (no Android / Room), so they can be unit-tested and then applied inside one Room
 * transaction by the ViewModel.
 */
object CurrencyRebase {
    /**
     * `amountCents` is always denominated in the primary currency. When the primary currency changes, every record is
     * re-derived from its own original amount + original currency, so totals never mix two currencies.
     * Records already in [newPrimary] become exact (amount == original, rate 1.0); foreign ones use [rates].
     */
    fun rebase(
        expenses: List<Expense>,
        oldPrimary: String,
        newPrimary: String,
        rates: Map<String, Double>,
    ): List<Expense> {
        val target = CurrencyCatalog.normalize(newPrimary)
        val old = CurrencyCatalog.normalize(oldPrimary)
        if (old == target) return emptyList()
        return expenses.mapNotNull { e ->
            val cur = CurrencyCatalog.normalize(e.currencyCode)
            val orig = e.effectiveOriginalCents
            val amount = if (cur == target) orig else CurrencyCatalog.convertCents(orig, cur, target, rates).coerceAtLeast(1L)
            val fx = if (cur == target) 1.0 else CurrencyCatalog.rate(cur, target, rates)
            val fee = if (e.installmentFeeCents > 0L) CurrencyCatalog.convertCents(e.installmentFeeCents, old, target, rates) else 0L
            val next = e.copy(amountCents = amount, fxRateSnapshot = fx, originalAmountCents = orig, installmentFeeCents = fee)
            if (next == e) null else next
        }
    }

    /**
     * One-time repair for data written before rebasing existed: a record whose currency equals the current primary
     * must have amount == original. Returns only the rows that need fixing.
     */
    fun repairPrimaryRows(expenses: List<Expense>, primary: String): List<Expense> {
        val p = CurrencyCatalog.normalize(primary)
        return expenses.filter {
            CurrencyCatalog.normalize(it.currencyCode) == p && it.originalAmountCents > 0L && it.amountCents != it.originalAmountCents
        }.map { it.copy(amountCents = it.originalAmountCents, fxRateSnapshot = 1.0) }
    }
}

/** Result of an installment edit: rows to update, ids to delete, rows to insert. */
data class GroupEdit(
    val updates: List<Expense> = emptyList(),
    val deleteIds: List<Long> = emptyList(),
    val inserts: List<Expense> = emptyList(),
)

object InstallmentEdits {
    /** A period counts as already paid once its date has passed; paid periods are never rewritten. */
    fun isPaid(e: Expense, nowMs: Long): Boolean = e.createdAt <= nowMs

    private fun primaryFor(base: Expense, perOrig: Long, primaryCur: String): Long =
        if (base.currencyCode.equals(primaryCur, true)) perOrig
        else (perOrig * base.fxRateSnapshot).toLong().coerceAtLeast(1L)

    /**
     * Change the per-period amount for [target] (and later periods when [applyToRemaining]).
     * The period the user picked is always changed; other already-paid periods are left untouched.
     */
    fun changeAmount(
        group: List<Expense>,
        target: Expense,
        newPerPeriodOrig: Long,
        applyToRemaining: Boolean,
        primaryCur: String,
        nowMs: Long,
    ): GroupEdit {
        if (newPerPeriodOrig <= 0L) return GroupEdit()
        val targets = if (applyToRemaining) group.filter { it.installmentIndex >= target.installmentIndex } else group.filter { it.id == target.id }
        val editable = targets.filter { it.id == target.id || !isPaid(it, nowMs) }
        return GroupEdit(updates = editable.map {
            it.copy(originalAmountCents = newPerPeriodOrig, amountCents = primaryFor(it, newPerPeriodOrig, primaryCur))
        })
    }

    /**
     * Change the number of periods. Paid periods keep their amounts; only future periods get the new per-period amount.
     * The total can't drop below the number of periods already paid. All rows end up with the same installmentTotal.
     */
    fun resize(
        group: List<Expense>,
        newTotal: Int,
        perPeriodOrig: Long,
        primaryCur: String,
        nowMs: Long,
        addMonths: (Long, Int) -> Long,
    ): GroupEdit {
        if (group.isEmpty() || perPeriodOrig <= 0L) return GroupEdit()
        val sorted = group.sortedWith(compareBy({ it.installmentIndex }, { it.createdAt }))
        val base = sorted.first()
        val paidCount = sorted.count { isPaid(it, nowMs) }
        val n = newTotal.coerceIn(maxOf(2, paidCount), 36)
        val primaryPer = primaryFor(base, perPeriodOrig, primaryCur)
        val updates = sorted.take(n).mapIndexed { idx, item ->
            val paid = isPaid(item, nowMs)
            item.copy(
                installmentIndex = idx + 1,
                installmentTotal = n,
                originalAmountCents = if (paid) item.effectiveOriginalCents else perPeriodOrig,
                amountCents = if (paid) item.amountCents else primaryPer,
                showOnMap = idx == 0,
            )
        }
        val deletes = if (sorted.size > n) sorted.drop(n).map { it.id } else emptyList()
        val inserts = if (sorted.size < n) (sorted.size until n).map { idx ->
            base.copy(
                id = 0L,
                createdAt = addMonths(base.createdAt, idx),
                installmentIndex = idx + 1,
                installmentTotal = n,
                originalAmountCents = perPeriodOrig,
                amountCents = primaryPer,
                showOnMap = false,
            )
        } else emptyList()
        return GroupEdit(updates, deletes, inserts)
    }

    /**
     * Settle early from [fromIndex]: that period absorbs all remaining amounts; later periods are deleted; and
     * every surviving row gets installmentTotal = fromIndex so the group reads "k/k" consistently.
     */
    fun settle(group: List<Expense>, fromIndex: Int): GroupEdit {
        val target = group.firstOrNull { it.installmentIndex == fromIndex } ?: group.minByOrNull { it.installmentIndex } ?: return GroupEdit()
        val remaining = group.filter { it.installmentIndex >= target.installmentIndex }
        if (remaining.size <= 1) return GroupEdit()
        val newTotal = target.installmentIndex
        val note = if (target.note.isBlank()) "提前结清" else if (target.note.endsWith("提前结清")) target.note else "${target.note} · 提前结清"
        val settled = target.copy(
            originalAmountCents = remaining.sumOf { it.effectiveOriginalCents },
            amountCents = remaining.sumOf { it.amountCents },
            installmentTotal = newTotal,
            note = note,
        )
        val earlier = group.filter { it.installmentIndex < target.installmentIndex }.map { it.copy(installmentTotal = newTotal) }
        return GroupEdit(
            updates = earlier + settled,
            deleteIds = remaining.filter { it.id != target.id }.map { it.id },
        )
    }
}
