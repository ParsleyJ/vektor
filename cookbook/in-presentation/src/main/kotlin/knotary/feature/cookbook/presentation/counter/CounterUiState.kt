package knotary.feature.cookbook.presentation.counter

import androidx.compose.runtime.Immutable

@Immutable
public data class CounterUiState(
    public val count: Int = 0,
    public val label: String = "",
)
