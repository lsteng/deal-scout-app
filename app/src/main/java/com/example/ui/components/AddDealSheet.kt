package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.DealCategory
import com.example.data.currentTaiwanEpochDay
import com.example.data.epochDayToYmdString

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddDealBottomSheet(
    isImportingUrl: Boolean,
    onDismiss: () -> Unit,
    onImportUrl: (String) -> Unit,
    onSaveManual: (
        title: String,
        salePrice: Int?,
        originalPrice: Int?,
        discountAmount: Int?,
        itemCode: String?,
        storeName: String,
        endDateIso: String,
        imageUrl: String?,
        description: String,
        category: DealCategory,
    ) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var modeIndex by remember { mutableIntStateOf(0) } // 0 = URL import, 1 = Manual Sighting

    // URL mode state
    var urlInput by remember { mutableStateOf("https://www.daybuy.tw/costco/280607/") }

    // Manual mode state
    val defaultEndDate = remember {
        epochDayToYmdString(currentTaiwanEpochDay() + 7).replace("/", "-")
    }
    var title by remember { mutableStateOf("") }
    var salePrice by remember { mutableStateOf("") }
    var originalPrice by remember { mutableStateOf("") }
    var discountAmount by remember { mutableStateOf("") }
    var itemCode by remember { mutableStateOf("") }
    var storeName by remember { mutableStateOf("好市多內湖店") }
    var endDateIso by remember { mutableStateOf(defaultEndDate) }
    var imageUrl by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(DealCategory.SIGHTINGS) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            imageUrl = uri.toString()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.add_deal_title),
                style = MaterialTheme.typography.titleLarge,
            )

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = modeIndex == 0,
                    onClick = { modeIndex = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    modifier = Modifier.testTag("mode_import_url"),
                ) {
                    Text("貼上 daybuy 連結")
                }
                SegmentedButton(
                    selected = modeIndex == 1,
                    onClick = { modeIndex = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    modifier = Modifier.testTag("mode_manual_entry"),
                ) {
                    Text("手動目擊筆記")
                }
            }

            if (modeIndex == 0) {
                Text(
                    text = "貼上 daybuy.tw 任一篇賣場優惠或好市多文章網址，自動擷取商品照片、價格、折抵與優惠截止日。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text(stringResource(R.string.field_import_url)) },
                    leadingIcon = { Icon(Icons.Outlined.Link, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("import_url_input"),
                )
                Button(
                    onClick = { onImportUrl(urlInput.trim()) },
                    enabled = urlInput.isNotBlank() && !isImportingUrl,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("import_url_submit_button"),
                ) {
                    if (isImportingUrl) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("正在解析文章…")
                    } else {
                        Text(stringResource(R.string.action_parse_url))
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedCategory == DealCategory.SIGHTINGS,
                        onClick = { selectedCategory = DealCategory.SIGHTINGS },
                        label = { Text("賣場目擊情報") },
                    )
                    FilterChip(
                        selected = selectedCategory == DealCategory.COSTCO,
                        onClick = { selectedCategory = DealCategory.COSTCO },
                        label = { Text("好市多優惠") },
                    )
                    FilterChip(
                        selected = selectedCategory == DealCategory.MANUAL,
                        onClick = { selectedCategory = DealCategory.MANUAL },
                        label = { Text("自訂筆記") },
                    )
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.field_title)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_title_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = salePrice,
                        onValueChange = { salePrice = it.filter(Char::isDigit) },
                        label = { Text("特價 ($)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("manual_sale_price_input"),
                    )
                    OutlinedTextField(
                        value = originalPrice,
                        onValueChange = { originalPrice = it.filter(Char::isDigit) },
                        label = { Text("原價 ($)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = discountAmount,
                        onValueChange = { discountAmount = it.filter(Char::isDigit) },
                        label = { Text("現折 ($)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = storeName,
                        onValueChange = { storeName = it },
                        label = { Text("賣場分店") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f),
                    )
                    OutlinedTextField(
                        value = itemCode,
                        onValueChange = { itemCode = it },
                        label = { Text("貨號") },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f),
                    )
                }

                OutlinedTextField(
                    value = endDateIso,
                    onValueChange = { endDateIso = it },
                    label = { Text(stringResource(R.string.field_end_date)) },
                    supportingText = { Text("系統會依據此日期自動區分「未過期」與「已過期」") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_end_date_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = imageUrl,
                        onValueChange = { imageUrl = it },
                        label = { Text(stringResource(R.string.field_image_url)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .height(54.dp)
                            .testTag("pick_photo_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AddPhotoAlternate,
                            contentDescription = "從相簿選擇照片",
                        )
                    }
                }

                if (imageUrl.isNotBlank()) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = "已選商品照片預覽",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(14.dp)),
                    )
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.field_description)) },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_description_input"),
                )

                Button(
                    onClick = {
                        onSaveManual(
                            title,
                            salePrice.toIntOrNull(),
                            originalPrice.toIntOrNull(),
                            discountAmount.toIntOrNull(),
                            itemCode,
                            storeName,
                            endDateIso,
                            imageUrl,
                            description,
                            selectedCategory,
                        )
                        onDismiss()
                    },
                    enabled = title.trim().length >= 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("manual_save_button"),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
