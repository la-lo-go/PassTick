package org.ligi.passandroid.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.ligi.passandroid.R
import org.ligi.passandroid.export.PartScope
import org.ligi.passandroid.export.PartSelection
import org.ligi.passandroid.export.PassPart
import org.ligi.passandroid.export.canExport
import org.ligi.passandroid.export.pageFor
import org.ligi.passandroid.export.partScopes
import org.ligi.passandroid.imports.CodeScan
import org.ligi.passandroid.repository.PassBarcodeSnapshot
import org.ligi.passandroid.ui.state.PassUiModel
import org.ligi.passandroid.ui.state.displayableCodes

/** The number of document pages that a part can take. */
private val PassUiModel.pageCount: Int get() = if (hasDocument) documentPageCount else 0

/** True when the pass can hold the tickets of several persons. */
val PassUiModel.offersParts: Boolean get() = partScopes(displayableCodes().size, pageCount).size > 1

internal fun PassUiModel.codeSnapshots() = displayableCodes().map { PassBarcodeSnapshot(it.format, it.message, it.alternativeText) }

/** True when the code scan decides if a part can show an image of the pass. */
private val PassUiModel.followsPhotoRule: Boolean get() = isDocumentPass || isAppMade

/** The page or photo that a part with this code can offer to the user. */
private fun PassUiModel.offeredPage(code: PassBarcodeSnapshot, scan: CodeScan?): Int? =
    scan?.takeIf { followsPhotoRule }?.pageFor(code)

/** The parts of the choice. Without a [scan] no code part takes a page. */
fun PassUiModel.parts(selection: PartSelection, scan: CodeScan?): List<PassPart> =
    selection.parts(codeSnapshots(), pageCount) { offeredPage(it, scan) }

/** The code scan of an imported document. It is loading until [isLoaded]. */
internal data class LoadedScan(val scan: CodeScan?, val isLoaded: Boolean)

@Composable
internal fun rememberCodeScan(pass: PassUiModel, codeScan: suspend (String) -> CodeScan?): LoadedScan {
    val needed = pass.followsPhotoRule && pass.offersParts
    val loaded by produceState(LoadedScan(null, !needed), pass.id, needed) {
        if (needed) value = LoadedScan(codeScan(pass.id), true)
    }
    return loaded
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PartPicker(pass: PassUiModel, scan: CodeScan?, selection: PartSelection, onSelect: (PartSelection) -> Unit) {
    val codes = pass.codeSnapshots()
    val scopes = partScopes(codes.size, pass.pageCount)
    val scope = selection.scope.takeIf { it in scopes } ?: PartScope.WHOLE
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceRow(scopes, scope, { stringResource(scopeLabel(it)) }) { onSelect(selection.copy(scope = it)) }
        when (scope) {
            PartScope.CODE -> ChoiceRow(codes.indices.toList(), selection.code, { codeLabel(it, codes[it], pass, scan) }) {
                onSelect(selection.copy(code = it))
            }
            PartScope.PAGE -> ChoiceRow(List(pass.pageCount) { it }, selection.page, { stringResource(R.string.export_part_page, it + 1) }) {
                onSelect(selection.copy(page = it))
            }
            PartScope.SEPARATE -> if (codes.size > 1 && pass.pageCount > 1) {
                ChoiceRow(listOf(false, true), selection.separateByPage, {
                    stringResource(if (it) R.string.export_part_by_page else R.string.export_part_by_code)
                }) { onSelect(selection.copy(separateByPage = it)) }
            }
            PartScope.WHOLE -> Unit
        }
        val offered = when (scope) {
            PartScope.CODE -> listOfNotNull(codes.getOrNull(selection.code.coerceAtMost(codes.lastIndex)))
            PartScope.SEPARATE -> codes.takeUnless { selection.splitsByPage(codes.size, pass.pageCount) }.orEmpty()
            else -> emptyList()
        }
        PageOption(pass, scan, offered, selection, onSelect)
    }
}

/** The page switch, when a part with one of these [codes] can show its page. */
@Composable
private fun PageOption(
    pass: PassUiModel,
    scan: CodeScan?,
    codes: List<PassBarcodeSnapshot>,
    selection: PartSelection,
    onSelect: (PartSelection) -> Unit,
) {
    if (codes.any { pass.offeredPage(it, scan) != null }) {
        IncludePageSwitch(pass.hasDocument, selection.includePage) { onSelect(selection.copy(includePage = it)) }
    }
}

@Composable
private fun codeLabel(index: Int, code: PassBarcodeSnapshot, pass: PassUiModel, scan: CodeScan?): String {
    val name = stringResource(R.string.export_part_code, index + 1)
    val page = scan?.pageFor(code)
        ?: scan?.codes?.firstOrNull { it.format == code.format && it.message == code.message }?.pageIndex
    if (page == null || pass.pageCount <= 1) return name
    return stringResource(R.string.export_part_code_on_page, name, stringResource(R.string.export_part_page, page + 1))
}

@Composable
private fun IncludePageSwitch(isPdf: Boolean, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(if (isPdf) R.string.export_part_include_page else R.string.export_part_include_photo),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                stringResource(R.string.export_part_check_page),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A single choice as chips that wrap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceRow(items: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            FilterChip(selected = item == selected, onClick = { onSelect(item) }, label = { Text(label(item)) })
        }
    }
}

private fun scopeLabel(scope: PartScope): Int = when (scope) {
    PartScope.WHOLE -> R.string.export_part_whole
    PartScope.CODE -> R.string.export_part_one_code
    PartScope.PAGE -> R.string.export_part_one_page
    PartScope.SEPARATE -> R.string.export_part_separate
}

/** Asks which tickets to give before a pass file is shared or saved. With a [code] the sheet offers only that code. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PartSheet(
    pass: PassUiModel,
    saves: Boolean,
    codeScan: suspend (String) -> CodeScan?,
    onDismiss: () -> Unit,
    onConfirm: (List<PassPart>) -> Unit,
    code: Int? = null,
) {
    var selection by rememberSaveable(code) {
        mutableStateOf(if (code == null) PartSelection() else PartSelection(PartScope.CODE, code))
    }
    val loaded = rememberCodeScan(pass, codeScan)
    val parts = pass.parts(selection, loaded.scan)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val single = code?.let(pass.codeSnapshots()::getOrNull)
            Text(
                if (single == null) stringResource(R.string.export_section_tickets) else codeLabel(code, single, pass, loaded.scan),
                style = MaterialTheme.typography.headlineSmall,
            )
            if (single == null) {
                PartPicker(pass, loaded.scan, selection) { selection = it }
            } else {
                PageOption(pass, loaded.scan, listOf(single), selection) { selection = it }
            }
            if (selection.scope != PartScope.WHOLE) {
                Text(
                    stringResource(R.string.export_part_unsigned),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // The page switch must be visible before the files leave the app.
            Button(
                onClick = { onConfirm(parts) },
                enabled = canExport(parts, loaded.isLoaded),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(if (saves) R.string.pass_detail_save_pass_file else R.string.pass_detail_share_pass))
            }
        }
    }
}
