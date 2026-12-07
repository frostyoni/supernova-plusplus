package com.supernova.launcher.ui

import android.content.Context
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.data.DrawerGroup
import com.supernova.launcher.data.GalleryIconCodec
import com.supernova.launcher.data.ItemType
import com.supernova.launcher.data.LaunchableApp
import com.supernova.launcher.data.LauncherItem
import com.supernova.launcher.databinding.SheetAppEditBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// A placed folder's Edit sheet (a launcher action's too): name, icon
// (and Reshape, for a custom one), Swipe to open folder, and the swipe up and
// down actions. It is the app Edit sheet's layout with the app-only rows
// hidden. Name, icon and Reshape commit with Save, like the app sheet's
// fields; the swipe switch and actions commit at once, as the app sheet's
// swipe rows do.
object FolderEditSheet {
    private const val ROTATION_HALF = 45
    private const val ROTATION_FULL = 90
    private const val LAST_ITEM = -1
    private const val ORDINAL_HUNDRED = 100
    private const val ORDINAL_TEN = 10
    private const val ORDINAL_TEENS_START = 11
    private const val ORDINAL_TEENS_END = 13
    private const val ORDINAL_THIRD = 3
    private val ORDINAL_TEENS = ORDINAL_TEENS_START..ORDINAL_TEENS_END


    @Suppress("LongMethod", "CyclomaticComplexMethod")
    fun show(
        context: Context,
        scope: CoroutineScope,
        viewModel: LauncherViewModel,
        folder: LauncherItem,
        // Host-provided photo picker (the ActivityResult launcher is
        // registered on the activity).
        pickPhoto: PhotoPicker,
        // Opens the host's swipe action picker, calling back with the chosen
        // label (null = cleared) so the row can refresh without racing the
        // async model write.
        onEditSwipe: (down: Boolean, onPicked: (String?) -> Unit) -> Unit
    ) {
        val binding = SheetAppEditBinding.inflate(LayoutInflater.from(context))
        val dialog = Sheets.open(context)
        dialog.setContentView(binding.root)

        val originalName = folder.label
        val originalPack = folder.customIconPack
        val originalIcon = folder.customIconName
        val originalPhoto = folder.iconBase64
        val originalRaw = folder.iconRaw
        val icon = IconChoice(originalPack, originalIcon, originalPhoto, originalRaw)

        binding.editTitle.text = originalName.ifBlank { context.getString(R.string.folder) }
        binding.editLabel.setText(originalName)
        hideAppRows(binding)
        bindIconRows(scope, viewModel, binding, icon, pickPhoto, folderApps(viewModel, folder))
        val isFolder = folder.itemType == ItemType.FOLDER
        var rotation = folder.folderIconRotation
        fun renderRotation() {
            val degrees = rotation ?: viewModel.state.value.prefs.iconRotation
            binding.rotationSeek.progress = (degrees + ROTATION_HALF).coerceIn(0, ROTATION_FULL)
            binding.rotationValue.text = binding.root.context.getString(R.string.icon_rotation_value, degrees)
            binding.rotationDial.setAngle(degrees)
        }
        binding.rotationSeek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                rotation = value - ROTATION_HALF
                binding.rotationDial.setAngle(rotation)
                binding.rotationValue.text = binding.root.context.getString(R.string.icon_rotation_value, rotation)
            }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) = Unit
        })
        renderRotation()

        // Read live, so a re-open shows what a just-committed pick left.
        fun live(): LauncherItem? = viewModel.state.value.model.items.firstOrNull { it.id == folder.id }
        var swipeToOpen = live()?.swipeToOpen ?: folder.swipeToOpen
        var upLabel = live()?.swipeLabel
        var downLabel = live()?.swipeLabelDown
        fun renderSwipes() {
            val none = context.getString(R.string.swipe_none)
            // While the switch is on the swipe up is the folder's own; the
            // action it held is kept and comes back when the switch goes off.
            binding.swipeUpValue.text = if (swipeToOpen) context.getString(R.string.open_folder) else upLabel ?: none
            binding.swipeUpRow.isEnabled = !swipeToOpen
            binding.swipeUpRow.alpha = if (swipeToOpen) DISABLED_ALPHA else 1f
            binding.swipeDownValue.text = downLabel ?: none
        }
        // A locked desktop keeps the name and icon editable but hides the
        // swipe rows, as an app's Edit does.
        val swipeRows = if (viewModel.state.value.prefs.desktopLocked) View.GONE else View.VISIBLE
        binding.swipeToOpenRow.visibility = if (isFolder) swipeRows else View.GONE
        binding.swipeUpRow.visibility = swipeRows
        binding.swipeDownRow.visibility = swipeRows
        binding.swipeToOpenSwitch.isChecked = swipeToOpen
        renderSwipes()
        binding.swipeToOpenRow.setOnClickListener { binding.swipeToOpenSwitch.toggle() }
        binding.swipeToOpenSwitch.setOnCheckedChangeListener { _, checked ->
            swipeToOpen = checked
            viewModel.setFolderSwipeToOpen(folder.id, checked)
            renderSwipes()
        }
        binding.swipeUpRow.setOnClickListener {
            onEditSwipe(false) { picked -> upLabel = picked; renderSwipes() }
        }
        binding.swipeDownRow.setOnClickListener {
            onEditSwipe(true) { picked -> downLabel = picked; renderSwipes() }
        }

        bindOpenItem(context, viewModel, binding, folder, if (isFolder) swipeRows else View.GONE)

        binding.cancelButton.setOnClickListener { dialog.dismiss() }
        binding.saveButton.setOnClickListener {
            val typed = binding.editLabel.text?.toString().orEmpty().trim()
            if (typed.isNotEmpty() && typed != originalName) {
                if (isFolder) viewModel.renameFolder(folder.id, typed) else viewModel.renameShortcut(folder.id, typed)
            }
            if (icon.pack != originalPack || icon.name != originalIcon || icon.photo != originalPhoto) {
                if (icon.photo != null) {
                    viewModel.setFolderIcon(folder.id, null, null, icon.photo)
                } else {
                    viewModel.setFolderIcon(folder.id, icon.pack, icon.name)
                }
            }
            if (icon.savedRaw != originalRaw) viewModel.setFolderIconRaw(folder.id, icon.savedRaw)
            if (rotation != folder.folderIconRotation) viewModel.setFolderIconRotation(folder.id, rotation)
            dialog.dismiss()
        }

        dialog.show()
    }

    // A drawer folder's Edit: its name and icon, the same rows as a placed
    // folder's. Its apps have no home screen icon to swipe.
    fun showDrawerFolder(
        context: Context,
        scope: CoroutineScope,
        viewModel: LauncherViewModel,
        group: DrawerGroup,
        pickPhoto: PhotoPicker
    ) {
        val binding = SheetAppEditBinding.inflate(LayoutInflater.from(context))
        val dialog = Sheets.open(context)
        dialog.setContentView(binding.root)

        val icon = IconChoice(group.iconPack, group.iconName, group.iconBase64, group.iconRaw)
        val original = icon.copy()
        binding.editTitle.text = group.name
        binding.editLabel.setText(group.name)
        hideAppRows(binding)
        binding.rotationRow.visibility = View.GONE
        binding.swipeToOpenRow.visibility = View.GONE
        binding.folderOpenItemRow.visibility = View.GONE
        binding.swipeUpRow.visibility = View.GONE
        binding.swipeDownRow.visibility = View.GONE
        bindIconRows(scope, viewModel, binding, icon, pickPhoto, viewModel.appsInGroup(group))

        binding.cancelButton.setOnClickListener { dialog.dismiss() }
        binding.saveButton.setOnClickListener {
            val typed = binding.editLabel.text?.toString().orEmpty().trim()
            if (typed.isNotEmpty()) viewModel.renameGroup(group, typed)
            if (icon.copy(raw = icon.savedRaw) != original) {
                viewModel.setGroupIcon(
                    group.id,
                    group.copy(
                        iconPack = icon.pack, iconName = icon.name, iconBase64 = icon.photo, iconRaw = icon.savedRaw
                    )
                )
            }
            dialog.dismiss()
        }

        dialog.show()
    }

    // What the icon rows hold until Save.
    private data class IconChoice(var pack: String?, var name: String?, var photo: String?, var raw: Boolean) {
        val isCustom: Boolean get() = photo != null || name != null

        // Back on the default icon, a later custom one starts reshaped.
        val savedRaw: Boolean get() = raw && isCustom
    }

    // Open item: the member a tap launches when Swipe to open folder is on.
    // Quick choices cover the common cases; Custom keeps the granular one.
    @Suppress("CyclomaticComplexMethod")
    private fun bindOpenItem(
        context: Context,
        viewModel: LauncherViewModel,
        binding: SheetAppEditBinding,
        folder: LauncherItem,
        visibility: Int
    ) {
        val memberCount = viewModel.folderMembers(folder.id).size
        var openIndex = viewModel.state.value.model.items
            .firstOrNull { it.id == folder.id }?.folderOpenIndex ?: folder.folderOpenIndex
        fun render() {
            binding.folderOpenItemValue.text = when {
                openIndex < 0 -> context.getString(R.string.folder_open_last)
                openIndex == 0 -> context.getString(R.string.folder_open_first)
                openIndex == 1 -> context.getString(R.string.folder_open_second)
                else -> context.getString(R.string.folder_open_nth, ordinal(openIndex + 1))
            }
        }
        fun commit(value: Int) {
            openIndex = value
            viewModel.setFolderOpenIndex(folder.id, value)
            render()
        }
        fun promptCustom() {
            val input = EditText(context).apply {
                hint = context.getString(R.string.folder_open_custom_hint)
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
                setSingleLine()
            }
            val custom = MaterialAlertDialogBuilder(context)
                .setTitle(R.string.folder_open_custom_title)
                .setView(DialogField.wrap(input))
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            custom.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val typed = input.text?.toString()?.trim()?.toIntOrNull()
                if (typed == null || typed == 0 || typed > memberCount) {
                    input.error = context.getString(R.string.folder_open_custom_invalid)
                    return@setOnClickListener
                }
                commit(if (typed < 0) LAST_ITEM else typed - 1)
                custom.dismiss()
            }
        }
        binding.folderOpenItemRow.visibility = visibility
        render()
        binding.folderOpenItemRow.setOnClickListener {
            val options = arrayOf(
                context.getString(R.string.folder_open_first),
                context.getString(R.string.folder_open_second),
                context.getString(R.string.folder_open_last),
                context.getString(R.string.folder_open_custom)
            )
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.folder_open_item)
                .setItems(options) { _, which ->
                    when (which) {
                        0 -> commit(0)
                        1 -> commit(1)
                        2 -> commit(LAST_ITEM)
                        else -> promptCustom()
                    }
                }
                .show()
        }
    }

    private fun ordinal(value: Int): String {
        val suffix = when {
            value % ORDINAL_HUNDRED in ORDINAL_TEENS -> "th"
            value % ORDINAL_TEN == 1 -> "st"
            value % ORDINAL_TEN == 2 -> "nd"
            value % ORDINAL_TEN == ORDINAL_THIRD -> "rd"
            else -> "th"
        }
        return "$value$suffix"
    }

    // A folder's sheet keeps its name, icon and swipe rows; the preview,
    // style and shape are an app's.
    private fun hideAppRows(binding: SheetAppEditBinding) {
        binding.previewCard.visibility = View.GONE
        binding.hideLabelRow.visibility = View.GONE
        binding.shapeRow.visibility = View.GONE
        binding.variantRow.visibility = View.GONE
        binding.resetButton.visibility = View.GONE
    }

    // The sheet's parts plus the folder's apps; the apps lead the picker.
    @Suppress("LongParameterList")
    private fun bindIconRows(
        scope: CoroutineScope,
        viewModel: LauncherViewModel,
        binding: SheetAppEditBinding,
        icon: IconChoice,
        pickPhoto: PhotoPicker,
        // The folder's apps, whose icons lead the picker's grids (#255).
        apps: List<LaunchableApp>
    ) {
        val context = binding.root.context
        fun renderIcon() {
            binding.iconValue.text = icon.photo?.let { context.getString(R.string.icon_photo) }
                ?: icon.name?.let { IconPickerSheet.pickLabel(viewModel, icon.pack, it) }
                ?: context.getString(R.string.option_default)
            // The default icon is the folder's own preview: nothing to fit.
            binding.reshapeRow.visibility = if (icon.isCustom) View.VISIBLE else View.GONE
        }
        renderIcon()
        binding.reshapeSwitch.isChecked = !icon.raw
        binding.reshapeRow.setOnClickListener { binding.reshapeSwitch.toggle() }
        binding.reshapeSwitch.setOnCheckedChangeListener { _, checked -> icon.raw = !checked }

        // One row for the icon: Default, an app's icon, a photo or an icon pack.
        val onPhoto = { fromFiles: Boolean ->
            pickPhoto(fromFiles) { uri ->
                if (uri == null) return@pickPhoto
                scope.launch {
                    val encoded = withContext(Dispatchers.IO) {
                        GalleryIconCodec.encode(context.applicationContext, uri)
                    }
                    if (encoded == null) {
                        Toast.makeText(context, R.string.photo_load_failed, Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    icon.photo = encoded
                    icon.pack = null
                    icon.name = null
                    renderIcon()
                }
            }
        }
        binding.iconRow.setOnClickListener {
            IconPickerSheet.show(context, scope, viewModel, onPickPhoto = onPhoto, folderApps = apps) { pack, name ->
                icon.pack = pack
                icon.name = name
                // A pack icon (or a reset to default) replaces any photo.
                icon.photo = null
                renderIcon()
            }
        }
    }

    // A home or dock folder's apps in its own order; shortcuts and a
    // launcher action have no app icon to offer.
    private fun folderApps(viewModel: LauncherViewModel, folder: LauncherItem): List<LaunchableApp> {
        if (folder.itemType != ItemType.FOLDER) return emptyList()
        val apps = viewModel.state.value.apps
        return viewModel.folderMembers(folder.id)
            .filter { it.itemType == ItemType.APP }
            .mapNotNull { item ->
                apps.firstOrNull {
                    it.packageName == item.packageName && it.className == item.className &&
                        it.userSerial == item.userSerial
                }
            }
    }

    private const val DISABLED_ALPHA = 0.5f
}
