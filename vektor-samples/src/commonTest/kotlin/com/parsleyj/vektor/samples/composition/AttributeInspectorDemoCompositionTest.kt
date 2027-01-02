package com.parsleyj.vektor.samples.composition

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.parsleyj.vektor.samples.AttributeInspectorDemo
import kotlin.test.Test

/**
 * The inspector demo's `OutlinedTextField`s must measure. With material3 1.11.0-alpha07 on
 * Compose 1.12 the text field's measure policy threw `NoSuchElementException` on first
 * layout (Android crash on opening the demo).
 */
@OptIn(ExperimentalTestApi::class)
class AttributeInspectorDemoCompositionTest {
    @Test
    fun inspectorMountsAndShowsItsFields() =
        runComposeUiTest {
            setContent { AttributeInspectorDemo() }
            onNodeWithText(text = "width").assertExists()
        }
}
