package com.example.tusha.ui.planning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.tusha.data.finance.parseWholeToman
import com.example.tusha.data.planning.Commitment
import com.example.tusha.data.planning.MarketProvider
import com.example.tusha.data.planning.MarketSession
import com.example.tusha.data.planning.MonthlyPlan
import com.example.tusha.data.planning.PlanValues
import com.example.tusha.data.planning.PlanningCycle
import com.example.tusha.data.planning.Provider
import com.example.tusha.data.planning.QuoteState
import com.example.tusha.data.repository.LedgerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class PlanningEditor(
    val plan: MonthlyPlan,
    val initial: String = plan.draft.initial?.toString().orEmpty(),
    val amounts: Map<Provider, String> = plan.draft.commitments.filterValues { !it.skipped }
        .mapValues { it.value.amount.toString() },
    val savings: String = plan.draft.savings.takeIf { it > 0 }?.toString().orEmpty(),
) {
    val canContinue: Boolean get() = (0..plan.step).all(::isStepValid)

    fun canJumpTo(step: Int): Boolean = step in 0..plan.furthestStep &&
        (step <= plan.step || (0 until step).all(::isStepValid))

    fun isStepCompleted(step: Int): Boolean =
        (step in 0 until plan.furthestStep || step == 3 && plan.completed == plan.draft) &&
            (0..step).all(::isStepValid)

    private fun isStepValid(step: Int): Boolean = when (step) {
        0 -> parseWholeToman(initial) != null
        1 -> plan.draft.initial != null && amounts.values.all { it.isEmpty() || parseWholeToman(it) != null }
        2 -> savings.isEmpty() || parseWholeToman(savings)?.let { it <= plan.draft.available } == true
        3 -> plan.draft.initial != null && plan.draft.isValid()
        else -> false
    }
}

@HiltViewModel
class PlanningViewModel @Inject constructor(private val repository: LedgerRepository) : ViewModel() {
    val plans = repository.plans.catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    private val mutableEditor = MutableStateFlow<PlanningEditor?>(null)
    val editor = mutableEditor.asStateFlow()
    private val mutableQuotes = MutableStateFlow<Map<MarketProvider, QuoteState>>(emptyMap())
    val quotes = mutableQuotes.asStateFlow()
    val error = MutableStateFlow(false)
    val saving = MutableStateFlow(false)
    private var active: Int? = null
    private var loading: Job? = null
    private var watchingQuotes: Job? = null
    private var market: MarketSession? = null
    private val writes = Mutex()

    fun start(cycle: PlanningCycle) {
        if (active == cycle.id) return
        close()
        active = cycle.id
        val session = MarketSession(viewModelScope)
        market = session
        watchingQuotes = viewModelScope.launch { session.quotes.collect { mutableQuotes.value = it } }
        load(cycle)
    }

    private fun load(cycle: PlanningCycle) {
        loading = viewModelScope.launch {
            error.value = false
            try {
                val current = writes.withLock { repository.plan(cycle.id) }
                if (active == cycle.id) mutableEditor.value = PlanningEditor(current ?: MonthlyPlan(
                    cycle.id, cycle.start.toEpochDay(), cycle.end.toEpochDay(), PlanValues(),
                ))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error.value = true
            }
        }
    }

    fun retryLoad(cycle: PlanningCycle) {
        if (active == cycle.id && loading?.isActive != true && mutableEditor.value == null) load(cycle)
    }

    fun close() {
        active = null
        loading?.cancel()
        watchingQuotes?.cancel()
        market?.close()
        market = null
        mutableEditor.value = null
        mutableQuotes.value = emptyMap()
        error.value = false
    }

    fun retry(providers: List<MarketProvider>) { market?.retry(providers) }
    fun pauseQuotes() { market?.pause() }

    fun retrySave() {
        if (!saving.value) mutableEditor.value?.let { save(it.plan) }
    }

    fun initial(value: String) = change { editor ->
        val amount = parseWholeToman(value)
        val draft = if (amount != null || value.isEmpty()) editor.plan.draft.copy(initial = amount) else editor.plan.draft
        editor.withBalance(draft).copy(initial = value)
    }

    fun amount(provider: Provider, value: String) = change { editor ->
        val amount = parseWholeToman(value)
        val draft = editor.plan.draft
        val commitments = when {
            amount == 0L || value.isEmpty() -> draft.commitments - provider
            amount != null -> draft.commitments + (provider to Commitment(amount, draft.commitments[provider]?.paid == true))
            else -> draft.commitments
        }
        editor.withBalance(draft.copy(commitments = commitments)).copy(amounts = editor.amounts + (provider to value))
    }

    fun paid(provider: Provider, paid: Boolean) = change { editor ->
        val draft = editor.plan.draft
        val commitment = draft.commitments[provider]?.takeUnless { it.skipped } ?: return@change editor
        editor.copy(plan = editor.plan.copy(draft = draft.copy(commitments =
            draft.commitments + (provider to commitment.copy(paid = paid)))))
    }

    fun toggleSkip(provider: Provider) = change { editor ->
        val current = editor.plan.draft
        val commitments = if (current.commitments[provider]?.skipped == true) current.commitments - provider
        else current.commitments + (provider to Commitment(0, skipped = true))
        editor.withBalance(current.copy(commitments = commitments)).copy(amounts = editor.amounts - provider)
    }

    fun savings(value: String) = change { editor ->
        val draft = editor.plan.draft
        val amount = if (value.isEmpty()) 0L else parseWholeToman(value)
        if (amount == null || amount > draft.available) editor.copy(savings = value)
        else editor.copy(plan = editor.plan.copy(draft = draft.copy(savings = amount)), savings = value)
    }

    fun next() = change { editor ->
        val plan = editor.plan
        if (!editor.canContinue || plan.step >= 3) editor
        else {
            val next = plan.step + 1
            editor.copy(plan = plan.copy(step = next, furthestStep = maxOf(next, plan.furthestStep)))
        }
    }

    fun jumpTo(step: Int) = change { editor ->
        if (editor.canJumpTo(step)) editor.copy(plan = editor.plan.copy(step = step)) else editor
    }

    fun back(): Boolean {
        if (saving.value) return true
        val step = mutableEditor.value?.plan?.step ?: return false
        if (step == 0) return false
        jumpTo(step - 1)
        return true
    }

    fun finish(onCompleted: () -> Unit) {
        val editor = mutableEditor.value ?: return
        val plan = editor.plan
        if (!editor.canContinue || saving.value || plan.step != 3) return
        saving.value = true
        save(plan.copy(completed = plan.draft, step = 0)) {
            if (active == plan.cycle) onCompleted()
        }
    }

    private fun change(transform: (PlanningEditor) -> PlanningEditor) {
        val editor = mutableEditor.value ?: return
        if (saving.value) return
        val updated = transform(editor)
        mutableEditor.value = updated
        if (editor.plan != updated.plan) save(updated.plan)
    }

    private fun save(plan: MonthlyPlan, onCompleted: (() -> Unit)? = null) {
        viewModelScope.launch {
            writes.withLock {
                try {
                    repository.savePlan(plan)
                    if (active == plan.cycle) error.value = false
                    onCompleted?.invoke()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (active == plan.cycle) error.value = true
                } finally {
                    if (onCompleted != null) saving.value = false
                }
            }
        }
    }
}

private fun PlanningEditor.withBalance(draft: PlanValues): PlanningEditor {
    val savingsAmount = draft.savings.coerceAtMost(draft.available)
    return copy(
        plan = plan.copy(draft = draft.copy(savings = savingsAmount)),
        savings = if (savingsAmount == draft.savings) savings else savingsAmount.toString(),
    )
}
