package org.gridfield.app

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import org.gridfield.app.data.Coordinate
import org.gridfield.app.data.GraphicKind
import org.gridfield.app.data.Mission
import org.gridfield.app.data.MissionCodec
import org.gridfield.app.data.MissionGraphic
import org.gridfield.app.data.MissionItem
import org.gridfield.app.data.MissionRepository
import org.gridfield.app.data.MissionSymbol
import org.gridfield.app.map.DrawTool
import org.gridfield.app.map.MgrsCoordinates
import org.gridfield.app.map.MissionOverlay
import org.gridfield.app.map.SymbolDrawable
import org.gridfield.app.symbology.Affiliation
import org.gridfield.app.symbology.ControlMeasures
import org.gridfield.app.symbology.Echelon
import org.gridfield.app.symbology.Mobility
import org.gridfield.app.symbology.OrderOfBattle
import org.gridfield.app.symbology.TextField
import org.gridfield.app.symbology.MeasureGeometry
import org.gridfield.app.symbology.MeasureStyle
import org.gridfield.app.symbology.Sidc
import org.gridfield.app.symbology.Status
import org.gridfield.app.symbology.SymbolCatalog
import org.gridfield.app.symbology.SymbolGroup
import org.gridfield.app.symbology.SymbolLabels
import org.gridfield.app.symbology.SymbolRenderer
import org.osmdroid.views.MapView
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The floating toolbar, the bar that follows the active tool or selection,
 * and the dialogs for symbols, graphics, and missions.
 */
internal class MissionTools(
    private val activity: ComponentActivity,
    private val map: MapView,
    frame: FrameLayout,
    private val model: MapViewModel,
    private val export: (ids: Set<String>?, kmz: Boolean, name: String) -> Unit,
    private val importFile: () -> Unit,
    private val goTo: (List<Coordinate>) -> Unit
) : MissionOverlay.Listener {
    private class Choice(val name: String, val unit: Boolean, val code: (Affiliation) -> Sidc)

    val overlay = MissionOverlay(map, this)

    private val density = activity.resources.displayMetrics.density
    private val prefs = activity.getSharedPreferences("gridfield", Context.MODE_PRIVATE)
    private val toolbar = column()
    private val toolbarScroll = ScrollView(activity)
    private val bar = column()
    private val hint = txt("", 12, PRIMARY)
    private val barButtons = row()
    private val toolButtons = mutableMapOf<DrawTool, ImageButton>()
    private val extraButtons = mutableListOf<View>()
    private val toggleButton: ImageButton
    private var expanded = prefs.getBoolean("missionTools", false)
    private var available = true
    private var lastAffiliation = Affiliation.FRIEND
    private var lastSymbol: Sidc? = null
    private var refreshMissions: (() -> Unit)? = null

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            when {
                overlay.tool != DrawTool.NONE -> overlay.tool = DrawTool.NONE
                else -> overlay.select(null)
            }
            refresh()
        }
    }

    private val categories: List<Pair<String, List<Choice>>> by lazy {
        SymbolGroup.entries.map { group ->
            val unit = group == SymbolGroup.GROUND_UNIT || group == SymbolGroup.SOF
            group.title to SymbolCatalog.inGroup(group).map { def -> Choice(def.name, unit) { def.sidc(it) } }
        } + ("Control points" to ControlMeasures.of(MeasureGeometry.POINT).map { measure ->
            Choice(measure.name, false) { measure.sidc(it) }
        })
    }

    init {
        overlay.snapMeters = prefs.getInt("missionSnap", 0).takeIf { it == 10 || it == 100 } ?: 0
        toggleButton = iconButton(Glyph.TOOLS, "Mission drawing tools") {
            expanded = !expanded
            prefs.edit().putBoolean("missionTools", expanded).apply()
            if (!expanded) overlay.tool = DrawTool.NONE
            refresh()
        }
        fun tool(tool: DrawTool, glyph: Glyph, description: String) {
            val button = iconButton(glyph, description) {
                overlay.tool = if (overlay.tool == tool) DrawTool.NONE else tool
                refresh()
            }
            toolButtons[tool] = button
            toolbar.addView(button, toolParams())
        }
        tool(DrawTool.SYMBOL, Glyph.SYMBOL, "Place a military symbol")
        tool(DrawTool.LINE, Glyph.LINE, "Draw a line")
        tool(DrawTool.ARROW, Glyph.ARROW, "Draw an arrow")
        tool(DrawTool.AREA, Glyph.AREA, "Draw an area")
        tool(DrawTool.TEXT, Glyph.TEXT, "Add a text label")
        extraButtons += iconButton(Glyph.DELETE, "Delete the selected item", action = ::deleteSelected)
            .also { toolbar.addView(it, toolParams()) }
        extraButtons += iconButton(Glyph.LAYERS, "Missions and layer visibility", action = ::showMissions)
            .also { toolbar.addView(it, toolParams()) }

        toolbar.addView(toggleButton, toolParams(last = true))
        toolbarScroll.isVerticalScrollBarEnabled = false
        toolbarScroll.addView(toolbar)
        frame.addView(toolbarScroll, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.BOTTOM).apply {
            setMargins(px(12), px(112), px(12), px(41))
        })

        bar.background = panel(0xF0162119.toInt(), 10, BORDER)
        bar.setPadding(px(8), px(6), px(8), px(7))
        bar.isClickable = true
        bar.addView(hint, LinearLayout.LayoutParams(-1, -2))
        bar.addView(barButtons, LinearLayout.LayoutParams(-1, px(46)).apply { topMargin = px(5) })
        frame.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(px(68), 0, px(74), px(41))
        })
        activity.onBackPressedDispatcher.addCallback(activity, back)
        refresh()
    }

    fun render(state: MapState) {
        if (overlay.missions !== state.missions) {
            overlay.missions = state.missions
            refreshMissions?.invoke()
            refresh()
        }
    }

    /** The diagram tools work on the flat map only. The 3D view shows missions without editing them. */

    fun setAvailable(enabled: Boolean) {
        if (available == enabled) return
        available = enabled
        if (!enabled) {
            overlay.tool = DrawTool.NONE
            overlay.select(null)
        }
        refresh()
    }

    /** Offers what can be started at a long-pressed location. */
    fun showAddMenu(point: Coordinate, addWaypoint: (Coordinate) -> Unit) {
        map.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val choices = listOf("Waypoint", "Military symbol", "Line from here", "Arrow from here", "Area from here",
            "Text label")
        AlertDialog.Builder(activity).setTitle(describe(point))
            .setItems(choices.toTypedArray()) { _, which ->
                when (which) {
                    0 -> addWaypoint(point)
                    1 -> showSymbolDialog(point, null)
                    5 -> showTextDialog(point, null)
                    else -> {
                        expanded = true
                        overlay.begin(listOf(DrawTool.LINE, DrawTool.ARROW, DrawTool.AREA)[which - 2], point)
                        refresh()
                    }
                }
            }.setNegativeButton("Cancel", null).show()
    }

    // Overlay callbacks.

    override fun onDraftChanged() = refresh()
    override fun onSelectionChanged() = refresh()
    override fun onMessage(text: String) = toast(text)
    override fun onItemEdited(item: MissionItem) = model.saveMissionItem(item)

    override fun onShapeFinished(kind: GraphicKind, points: List<Coordinate>) = showGraphicDialog(kind, points, null)

    override fun onPlace(tool: DrawTool, point: Coordinate) {
        if (tool == DrawTool.SYMBOL) showSymbolDialog(point, null)
        else if (tool == DrawTool.TEXT) showTextDialog(point, null)
    }

    // Toolbar and context bar.

    private fun refresh() {
        toolbarScroll.visibility = if (available) View.VISIBLE else View.GONE
        toggleButton.setImageDrawable(ToolIcon(if (expanded) Glyph.COLLAPSE else Glyph.TOOLS, PRIMARY))
        toggleButton.contentDescription = if (expanded) "Hide mission drawing tools" else "Mission drawing tools"
        toolButtons.forEach { (tool, button) ->
            button.visibility = if (expanded) View.VISIBLE else View.GONE
            button.isSelected = overlay.tool == tool
            button.background = controlBackground(overlay.tool == tool)
            (button.tag as? Glyph)?.let {
                button.setImageDrawable(ToolIcon(it, if (overlay.tool == tool) BACKGROUND else PRIMARY))
            }
        }
        extraButtons.forEach { it.visibility = if (expanded) View.VISIBLE else View.GONE }

        val tool = overlay.tool
        val selected = overlay.selected
        back.isEnabled = available && (tool != DrawTool.NONE || selected != null)
        barButtons.removeAllViews()
        if (!available || (tool == DrawTool.NONE && selected == null)) {
            bar.visibility = View.GONE
            return
        }
        bar.visibility = View.VISIBLE
        fun add(view: View) = barButtons.addView(view, LinearLayout.LayoutParams(0, -1, 1f).apply {
            if (barButtons.childCount > 0) marginStart = px(5)
        })
        if (tool != DrawTool.NONE) {
            val snap = when (overlay.snapMeters) {
                0 -> "Snap off"
                else -> "Snap ${overlay.snapMeters} m"
            }
            add(textButton(snap, "Snap points to the MGRS grid. Now: $snap") {
                overlay.snapMeters = when (overlay.snapMeters) {
                    0 -> 100
                    100 -> 10
                    else -> 0
                }
                prefs.edit().putInt("missionSnap", overlay.snapMeters).apply()
                refresh()
            })
        }
        when (tool) {
            DrawTool.SYMBOL -> hint.text = "Tap the map to place a symbol."
            DrawTool.TEXT -> hint.text = "Tap the map to place a text label."
            DrawTool.LINE, DrawTool.ARROW, DrawTool.AREA -> {
                val name = tool.name.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() }
                val count = overlay.draft.size
                hint.text = when {
                    overlay.freehand -> "$name: drag one finger to draw it. Two fingers still move the map."
                    count == 0 -> "$name: tap the map to add points."
                    else -> "$name: $count ${if (count == 1) "point" else "points"}. Drag the last point to adjust. " +
                        "Double-tap or Done to finish."
                }
                add(iconButton(Glyph.FREEHAND, "Freehand drawing", filled = overlay.freehand) {
                    overlay.freehand = !overlay.freehand
                    if (overlay.freehand && overlay.draft.isNotEmpty()) overlay.tool = tool
                    refresh()
                })
                add(iconButton(Glyph.UNDO, "Remove the last point") { overlay.undo() })
                add(iconButton(Glyph.DONE, "Finish the shape", filled = true) { overlay.finish() })
            }
            DrawTool.NONE -> if (selected != null) {
                hint.text = describe(selected)
                add(iconButton(Glyph.EDIT, "Edit the selected item") { edit(selected) })
                if (overlay.selectedVertex != null) {
                    add(iconButton(Glyph.REMOVE_POINT, "Remove the highlighted point") { overlay.removeSelectedVertex() })
                }
                add(iconButton(Glyph.DELETE, "Delete the selected item", action = ::deleteSelected))
            }
        }
        add(iconButton(Glyph.CANCEL, if (tool != DrawTool.NONE) "Stop drawing" else "Clear the selection") {
            if (tool != DrawTool.NONE) overlay.tool = DrawTool.NONE else overlay.select(null)
            refresh()
        })
    }

    private fun describe(point: Coordinate) = MgrsCoordinates.at(point, model.state.value.settings.precision)
        ?: String.format(Locale.ROOT, "%.5f, %.5f", point.lat, point.lon)

    private fun describe(item: MissionItem): String = when (item) {
        is MissionSymbol -> {
            val name = Sidc.parseOrNull(item.sidc)?.let { runCatching { SymbolRenderer.render(it).name }.getOrNull() }
                ?: "Symbol"
            listOf(item.designation, name).filter(String::isNotBlank).joinToString(", ") + "\n" + describe(item.point) +
                "  Drag to move."
        }
        is MissionGraphic -> {
            val measure = item.sidc?.let(Sidc::parseOrNull)?.let(ControlMeasures::find)
            val name = measure?.name ?: when (item.kind) {
                GraphicKind.TEXT -> "Text label"
                GraphicKind.FREEHAND -> "Freehand line"
                else -> item.kind.name.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() }
            }
            listOf(name, item.label).filter(String::isNotBlank).joinToString(": ") + "\n" +
                if (item.kind == GraphicKind.TEXT) "Drag to move."
                else "Drag a point to move it, or a midpoint to add one. Tap a point to remove it."
        }
    }

    private fun edit(item: MissionItem) = when (item) {
        is MissionSymbol -> showSymbolDialog(item.point, item)
        is MissionGraphic -> if (item.kind == GraphicKind.TEXT) showTextDialog(item.points.first(), item)
            else showGraphicDialog(item.kind, item.points, item)
    }

    private fun deleteSelected() {
        val item = overlay.selected
        if (item == null) {
            overlay.tool = DrawTool.NONE
            refresh()
            toast("Tap a symbol or shape to select it, then delete.")
            return
        }
        AlertDialog.Builder(activity).setTitle("Delete this item?")
            .setMessage(describe(item).substringBefore('\n'))
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                overlay.select(null)
                model.deleteMissionItem(item.id)
            }.show()
    }

    // Dialogs.

    private fun showSymbolDialog(point: Coordinate, existing: MissionSymbol?) {
        var affiliation = lastAffiliation
        var status = Status.PRESENT
        var echelon: Echelon? = null
        var mobility: Mobility? = null
        var category = 0
        var choice = 0
        var custom: Sidc? = null
        // Narrows the symbol list, which runs to hundreds of entries in some categories.
        var filter = ""
        var loading = true

        val (scroll, content) = form()
        val preview = ImageView(activity)
        val name = txt("", 16, PRIMARY, bold = true)
        val code = txt("", 13, ACCENT, mono = true)
        val header = row()
        header.addView(preview, LinearLayout.LayoutParams(px(104), px(104)))
        val captions = column().apply { setPadding(px(12), 0, 0, 0) }
        captions.addView(name)
        captions.addView(code)
        captions.addView(txt(describe(point), 12, MUTED, mono = true))
        header.addView(captions, LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(header)

        val affiliations = listOf(Affiliation.FRIEND, Affiliation.HOSTILE, Affiliation.NEUTRAL, Affiliation.UNKNOWN)
        val affiliationIds = affiliations.map { View.generateViewId() }
        val affiliationGroup = affiliationPicker(affiliations, affiliationIds)
        val customNote = txt("Typed code. Pick a symbol below to replace it.", 12, MUTED)
        val headquarters = check("Headquarters")
        val taskForce = check("Task force")
        val dummy = check("Feint or dummy")
        val designation = input("Designation, such as A/1-64", existing?.designation, 21)
        val higher = input("Higher formation", existing?.higherFormation, 21)
        val quantity = input("Quantity", existing?.quantity, 9)
        val info = input("Additional information", existing?.additionalInfo, 20)
        // The less used fields of the standard stay folded away until asked for.
        val reinforcedCodes = listOf("") + TextField.REINFORCED_MARKS.keys
        var reinforced = existing?.more?.get(TextField.REINFORCED).orEmpty().takeIf { it in reinforcedCodes }.orEmpty()
        var orderOfBattle: OrderOfBattle? = null
        val typed = TextField.entries.filter { it != TextField.REINFORCED }
            .associateWith { input(it.title, existing?.more?.get(it), it.limit) }
        val country = input("Country code, such as US", null, 2)
        val moreSection = column()
        val showMore = check("More fields")
        val unitSection = column()
        val equipmentSection = column()
        // Towed arrays belong to ships and submarines, which the picker does not offer them for.
        val mobilities = Mobility.entries.filter { it.code.startsWith("M") }

        fun entries(): List<Choice> {
            val all = categories[category].second
            val words = filter.trim().split(' ').filter(String::isNotEmpty)
            if (words.isEmpty()) return all
            // With nothing matching, the whole list is better than an empty one.
            return all.filter { entry -> words.all { entry.name.contains(it, ignoreCase = true) } }.ifEmpty { all }
        }
        fun selected() = entries().let { it.getOrNull(choice) ?: it.first() }
        fun base() = custom ?: selected().code(affiliation)
        fun isEquipment() = base().isGroundEquipment
        // A typed equipment code is not a unit: its positions 11 and 12 hold mobility.
        fun isUnit() = !isEquipment() && (custom?.let { !it.isTacticalGraphic } ?: selected().unit)
        fun compose(): Sidc {
            val unit = isUnit()
            val sidc = base().with(affiliation, status, if (unit) echelon else null,
                unit && headquarters.isChecked, unit && taskForce.isChecked, unit && dummy.isChecked)
            return (if (isEquipment()) sidc.withMobility(mobility) else sidc)
                .withCountry(country.text.toString()).withOrderOfBattle(orderOfBattle)
        }
        fun labels() = SymbolLabels(designation.text.toString().trim(), higher.text.toString().trim(),
            quantity.text.toString().trim(), info.text.toString().trim(),
            (typed.mapValues { it.value.text.toString().trim() } + (TextField.REINFORCED to reinforced))
                .filterValues(String::isNotEmpty))
        fun update() {
            if (loading) return
            val sidc = compose()
            val drawing = SymbolRenderer.render(sidc, labels())
            preview.setImageDrawable(SymbolDrawable(drawing, px(104)))
            name.text = drawing.name
            code.text = sidc.code
            unitSection.visibility = if (isUnit()) View.VISIBLE else View.GONE
            equipmentSection.visibility = if (isEquipment()) View.VISIBLE else View.GONE
            customNote.visibility = if (custom != null) View.VISIBLE else View.GONE
        }

        lateinit var symbolPicker: Spinner
        fun symbolAdapter(): ArrayAdapter<String> {
            val entries = entries()
            return object : ArrayAdapter<String>(activity, android.R.layout.simple_spinner_item, entries.map { it.name }) {
                private fun decorate(row: View, position: Int): View {
                    val text = row as TextView
                    val icon = SymbolDrawable(SymbolRenderer.render(entries[position].code(affiliation)), px(40))
                    icon.setBounds(0, 0, px(40), px(40))
                    text.setCompoundDrawablesRelative(icon, null, null, null)
                    text.compoundDrawablePadding = px(10)
                    text.minHeight = px(52)
                    text.gravity = Gravity.CENTER_VERTICAL
                    return text
                }

                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                    decorate(super.getView(position, convertView, parent), position)

                override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
                    decorate(super.getDropDownView(position, convertView, parent), position)
            }.apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        }

        val search = input("Search this category", null, 40)
        val categoryPicker = spinner(categories.map { it.first }, "Symbol category") { position ->
            if (position != category) {
                category = position
                choice = 0
                custom = null
                // Clearing the text reloads the list through its watcher.
                if (filter.isEmpty()) symbolPicker.adapter = symbolAdapter() else search.setText("")
                update()
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val text = s?.toString().orEmpty()
                if (text == filter) return
                // The symbol in use stays selected when the narrower list still holds it.
                val current = if (custom == null) selected() else null
                filter = text
                val index = entries().indexOf(current)
                if (index < 0 && text.isNotBlank()) custom = null
                choice = index.coerceAtLeast(0)
                symbolPicker.adapter = symbolAdapter()
                symbolPicker.setSelection(choice)
                update()
            }
        })
        symbolPicker = spinner(emptyList(), "Symbol") { position ->
            if (position != choice) {
                choice = position
                custom = null
                update()
            }
        }
        val echelonPicker = spinner(listOf("No echelon") + Echelon.entries.map { it.title }, "Echelon") { position ->
            echelon = Echelon.entries.getOrNull(position - 1)
            update()
        }
        val mobilityPicker = spinner(listOf("No mobility indicator") + mobilities.map { it.title }, "Mobility") {
                position ->
            mobility = mobilities.getOrNull(position - 1)
            update()
        }
        val reinforcedPicker = spinner(listOf("Not reinforced or reduced", "Reinforced (+)", "Reduced (-)",
            "Reinforced and reduced"), "Reinforced or reduced") { position ->
            reinforced = reinforcedCodes[position]
            update()
        }
        val orderPicker = spinner(listOf("No order of battle") + OrderOfBattle.entries.map { it.title },
            "Order of battle") { position ->
            orderOfBattle = OrderOfBattle.entries.getOrNull(position - 1)
            update()
        }
        val statusPicker = spinner(Status.entries.map { it.title }, "Status") { position ->
            status = Status.entries[position]
            update()
        }
        affiliationGroup.setOnCheckedChangeListener { _, id ->
            val picked = affiliations.getOrNull(affiliationIds.indexOf(id))
            if (picked != null && picked != affiliation) {
                affiliation = picked
                (symbolPicker.adapter as? ArrayAdapter<*>)?.notifyDataSetChanged()
                update()
            }
        }

        fun load(sidc: Sidc) {
            affiliation = sidc.affiliation
            status = sidc.status
            echelon = if (sidc.isTacticalGraphic) null else sidc.echelon
            mobility = sidc.mobility?.takeIf { it in mobilities }
            orderOfBattle = sidc.orderOfBattle
            country.setText(sidc.country)
            headquarters.isChecked = !sidc.isTacticalGraphic && sidc.headquarters
            taskForce.isChecked = !sidc.isTacticalGraphic && sidc.taskForce
            dummy.isChecked = !sidc.isTacticalGraphic && sidc.feintDummy
            custom = null
            val point = ControlMeasures.find(sidc)
            val match = SymbolCatalog.find(sidc)
            if (point != null) {
                category = categories.lastIndex
                choice = ControlMeasures.of(MeasureGeometry.POINT).indexOf(point).coerceAtLeast(0)
            } else if (match != null && match.exact) {
                category = SymbolGroup.entries.indexOf(match.def.group)
                choice = SymbolCatalog.inGroup(match.def.group).indexOf(match.def).coerceAtLeast(0)
            } else custom = sidc
            val index = affiliations.indexOf(affiliation)
            if (index >= 0) affiliationGroup.check(affiliationIds[index]) else affiliationGroup.clearCheck()
            categoryPicker.setSelection(category)
            symbolPicker.adapter = symbolAdapter()
            symbolPicker.setSelection(choice)
            statusPicker.setSelection(Status.entries.indexOf(status))
            echelonPicker.setSelection(echelon?.let { it.ordinal + 1 } ?: 0)
            mobilityPicker.setSelection(mobility?.let { mobilities.indexOf(it) + 1 } ?: 0)
            orderPicker.setSelection(orderOfBattle?.let { it.ordinal + 1 } ?: 0)
        }

        content.addView(label("Affiliation"))
        content.addView(affiliationGroup)
        content.addView(customNote)
        content.addView(label("Category"))
        content.addView(categoryPicker, LinearLayout.LayoutParams(-1, px(50)))
        content.addView(label("Symbol"))
        content.addView(search)
        content.addView(symbolPicker, LinearLayout.LayoutParams(-1, px(56)))
        unitSection.addView(label("Echelon"))
        unitSection.addView(echelonPicker, LinearLayout.LayoutParams(-1, px(50)))
        unitSection.addView(headquarters)
        unitSection.addView(taskForce)
        unitSection.addView(dummy)
        content.addView(unitSection)
        equipmentSection.addView(label("Mobility"))
        equipmentSection.addView(mobilityPicker, LinearLayout.LayoutParams(-1, px(50)))
        content.addView(equipmentSection)

        content.addView(label("Status"))
        content.addView(statusPicker, LinearLayout.LayoutParams(-1, px(50)))
        content.addView(designation)
        content.addView(higher)
        content.addView(quantity)
        content.addView(info)
        content.addView(showMore)
        moreSection.addView(label("Reinforced or reduced"))
        moreSection.addView(reinforcedPicker, LinearLayout.LayoutParams(-1, px(50)))
        typed.values.forEach(moreSection::addView)
        moreSection.addView(country)
        moreSection.addView(label("Order of battle"))
        moreSection.addView(orderPicker, LinearLayout.LayoutParams(-1, px(50)))
        content.addView(moreSection)
        reinforcedPicker.setSelection(reinforcedCodes.indexOf(reinforced))
        showMore.setOnCheckedChangeListener { _, checked -> moreSection.visibility = if (checked) View.VISIBLE else View.GONE }
        (listOf(designation, higher, quantity, info, country) + typed.values).forEach {
            it.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) = update()
            })
        }
        listOf(headquarters, taskForce, dummy).forEach { box -> box.setOnCheckedChangeListener { _, _ -> update() } }
        content.addView(textButton("Enter a symbol code", "Type a MIL-STD-2525C symbol code") {
            val field = input("15 character symbol code", compose().code, Sidc.LENGTH).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                typeface = Typeface.MONOSPACE
            }
            val (codeScroll, codeContent) = form()
            codeContent.addView(field)
            AlertDialog.Builder(activity).setTitle("Symbol code").setView(codeScroll)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Use") { _, _ ->
                    val typed = Sidc.parseOrNull(field.text.toString())
                    val measure = typed?.let(ControlMeasures::find)
                    when {
                        typed == null -> toast("A symbol code has 10 to 15 letters, digits, or dashes.")
                        typed.isTacticalGraphic && measure?.geometry != MeasureGeometry.POINT ->
                            toast("That code is a line or area graphic. Use the drawing tools for those.", long = true)
                        else -> {
                            load(typed)
                            update()
                        }
                    }
                }.show()
        }, LinearLayout.LayoutParams(-1, px(48)).apply { topMargin = px(8) })

        load(existing?.sidc?.let(Sidc::parseOrNull) ?: lastSymbol?.with(affiliation = lastAffiliation)
            ?: Sidc.parse("SFGPUCI---").with(affiliation = lastAffiliation))
        // Open the extra fields when the symbol already uses one of them.
        showMore.isChecked = existing?.more?.isNotEmpty() == true || country.text.isNotEmpty() || orderOfBattle != null
        moreSection.visibility = if (showMore.isChecked) View.VISIBLE else View.GONE
        loading = false
        update()

        val dialog = AlertDialog.Builder(activity).setTitle(if (existing == null) "Place symbol" else "Edit symbol")
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val sidc = compose()
                val text = labels()
                lastAffiliation = affiliation
                lastSymbol = sidc
                model.saveMissionItem(MissionSymbol(existing?.id ?: MissionRepository.newId(), point, sidc.code,
                    text.designation, text.higherFormation, text.quantity, text.additionalInfo, text.more))
            }.create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        dialog.show()
    }

    private fun showGraphicDialog(kind: GraphicKind, points: List<Coordinate>, existing: MissionGraphic?) {
        val geometry = when (kind) {
            GraphicKind.AREA -> MeasureGeometry.AREA
            GraphicKind.ARROW -> MeasureGeometry.ARROW
            else -> MeasureGeometry.LINE
        }
        // A plain graphic carries the code of the general branch it belongs to,
        // which keeps its affiliation color and planned status in the file.
        val generic = when (geometry) {
            MeasureGeometry.AREA -> "GA"
            MeasureGeometry.ARROW -> "OL"
            else -> "GL"
        }
        val measures = ControlMeasures.of(geometry)
        val plain = "Plain ${geometry.name.lowercase(Locale.ROOT)}"
        val stored = existing?.sidc?.let(Sidc::parseOrNull)
        var type = stored?.let(ControlMeasures::find)?.let { measures.indexOf(it) + 1 } ?: 0
        var affiliation = stored?.affiliation ?: lastAffiliation

        val (scroll, content) = form()
        val affiliations = listOf(Affiliation.FRIEND, Affiliation.HOSTILE, Affiliation.NEUTRAL, Affiliation.UNKNOWN)
        val affiliationIds = affiliations.map { View.generateViewId() }
        val affiliationGroup = affiliationPicker(affiliations, affiliationIds)
        affiliations.indexOf(affiliation).takeIf { it >= 0 }?.let { affiliationGroup.check(affiliationIds[it]) }
        affiliationGroup.setOnCheckedChangeListener { _, id ->
            affiliations.getOrNull(affiliationIds.indexOf(id))?.let { affiliation = it }
        }
        val names = listOf(plain) + measures.map {
            if (it.abbreviation.isEmpty()) it.name else "${it.name} (${it.abbreviation})"
        }
        val planned = check("Planned or anticipated (dashed)").apply { isChecked = stored?.anticipated == true }
        val text = input("Label, such as RED or IRON", existing?.label, 40)
        // A boundary names the unit on each side and shows their size. An axis of advance can be given a width.
        var echelon = stored?.echelon
        val other = input("Unit on the other side", existing?.otherLabel, 40)
        val echelonPicker = spinner(listOf("No size mark") + Echelon.entries.map { it.title }, "Boundary size") {
            echelon = Echelon.entries.getOrNull(it - 1)
        }
        echelonPicker.setSelection(echelon?.let { it.ordinal + 1 } ?: 0)
        val width = input("Width on the ground in meters", existing?.widthMeters?.let { it.roundToInt().toString() }, 6)
            .apply { inputType = InputType.TYPE_CLASS_NUMBER }
        val from = input("Effective from, such as 191400ZDEC26", existing?.effectiveFrom, MissionCodec.DATE_TIME_LIMIT)
        val until = input("Effective until", existing?.effectiveTo, MissionCodec.DATE_TIME_LIMIT)
        val timeSection = column().apply {
            addView(from)
            addView(until)
        }
        val boundarySection = column().apply {
            addView(other)
            addView(label("Size of the units it divides"))
            addView(echelonPicker, LinearLayout.LayoutParams(-1, px(50)))
        }
        fun style() = measures.getOrNull(type - 1)?.style ?: MeasureStyle.PLAIN
        fun arrange() {
            val boundary = style() == MeasureStyle.BOUNDARY
            boundarySection.visibility = if (boundary) View.VISIBLE else View.GONE
            width.visibility = if (style().wide) View.VISIBLE else View.GONE
            timeSection.visibility = if (measures.getOrNull(type - 1)?.timed == true) View.VISIBLE else View.GONE
            text.hint = if (boundary) "Unit on this side, such as 1-64" else "Label, such as RED or IRON"
        }
        val typePicker = spinner(names, "Graphic type") { type = it; arrange() }
        typePicker.setSelection(type)
        arrange()
        content.addView(label("Type"))
        content.addView(typePicker, LinearLayout.LayoutParams(-1, px(50)))
        content.addView(label("Affiliation"))
        content.addView(affiliationGroup)
        content.addView(planned)
        content.addView(text)
        content.addView(boundarySection)
        content.addView(width)
        content.addView(timeSection)
        content.addView(txt("${points.size} points, starting at ${describe(points.first())}", 12, MUTED, mono = true)
            .apply { setPadding(0, px(8), 0, 0) })

        val dialog = AlertDialog.Builder(activity).setTitle(if (existing == null) "New graphic" else "Edit graphic")
            .setView(scroll)
            .setNegativeButton(if (existing == null) "Discard" else "Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val status = if (planned.isChecked) Status.ANTICIPATED else Status.PRESENT
                val boundary = style() == MeasureStyle.BOUNDARY
                val timed = measures.getOrNull(type - 1)?.timed == true
                val sidc = (measures.getOrNull(type - 1)?.sidc(affiliation, status)
                    ?: Sidc.of(Sidc.TACTICAL_GRAPHIC, affiliation, 'G', status, generic))
                    .with(echelon = if (boundary) echelon else null)
                val meters = width.text.toString().toDoubleOrNull()
                    ?.takeIf { style().wide && it > 0 }
                    ?.coerceIn(MissionCodec.MIN_WIDTH, MissionCodec.MAX_WIDTH)
                lastAffiliation = affiliation
                model.saveMissionItem(MissionGraphic(existing?.id ?: MissionRepository.newId(), kind, points,
                    text.text.toString().trim(), sidc.code,
                    if (boundary) other.text.toString().trim() else "", meters,
                    if (timed) from.text.toString().trim() else "", if (timed) until.text.toString().trim() else ""))
            }.create()
        // A stray touch outside the dialog should not throw away a shape that was just drawn.
        dialog.setCanceledOnTouchOutside(existing != null)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        dialog.show()
    }

    private fun showTextDialog(point: Coordinate, existing: MissionGraphic?) {
        val (scroll, content) = form()
        val text = input("Label text", existing?.label, 40)
        content.addView(text)
        content.addView(txt(describe(point), 12, MUTED, mono = true))
        val dialog = AlertDialog.Builder(activity).setTitle(if (existing == null) "Text label" else "Edit text label")
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val value = text.text.toString().trim()
                if (value.isEmpty()) toast("Type some text for the label.")
                else model.saveMissionItem(MissionGraphic(existing?.id ?: MissionRepository.newId(), GraphicKind.TEXT,
                    listOf(point), value, existing?.sidc))
            }.create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.show()
        text.requestFocus()
    }

    private fun showMissions() {
        val (scroll, content) = form()
        val dialog = AlertDialog.Builder(activity).setTitle("Missions and courses of action").setView(scroll)
            .setPositiveButton("Done", null).create()

        fun action(title: String, onClick: () -> Unit) = content.addView(
            textButton(title, title, onClick), LinearLayout.LayoutParams(-1, px(48)).apply { topMargin = px(6) })

        fun build() {
            content.removeAllViews()
            val state = model.state.value
            if (state.missions.isEmpty()) {
                content.addView(txt("No missions yet. Place a symbol or draw a shape to start one, or add an empty " +
                    "one here. Each mission or course of action is a diagram you can show or hide.", 14, MUTED)
                    .apply { setPadding(0, px(8), 0, px(6)) })
            }
            state.missions.forEach { mission ->
                val line = row().apply { minimumHeight = px(54) }
                line.addView(RadioButton(activity).apply {
                    text = "${mission.name}\n${mission.items.size} items"
                    isChecked = mission.id == state.activeMission
                    contentDescription = "${mission.name}. Draw into this mission."
                    minHeight = px(52)
                    buttonTintList = tint()
                    setTextColor(PRIMARY)
                    setOnClickListener { model.setActiveMission(mission.id) }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                line.addView(Switch(activity).apply {
                    isChecked = mission.visible
                    contentDescription = "Show ${mission.name} on the map"
                    minimumHeight = px(48)
                    minimumWidth = px(48)
                    thumbTintList = tint()
                    setOnCheckedChangeListener { _, on -> model.setMissionVisible(mission.id, on) }
                })
                line.addView(iconButton(Glyph.MORE, "More actions for ${mission.name}") {
                    missionMenu(mission, dialog)
                }, LinearLayout.LayoutParams(px(46), px(46)).apply { marginStart = px(4) })
                content.addView(line)
            }
            action("New mission or course of action") { nameMission(null) }
            if (state.missions.any { it.items.isNotEmpty() } || state.waypoints.isNotEmpty()) {
                action("Export all as GeoJSON") { export(null, false, "GridField-missions") }
                action("Export all as KMZ") { export(null, true, "GridField-missions") }
            }
            action("Import a mission package") {
                dialog.dismiss()
                importFile()
            }
            content.addView(txt("The selected mission receives new symbols and drawings. Exports include saved " +
                "waypoints.", 12, MUTED).apply { setPadding(0, px(10), 0, 0) })
        }

        build()
        refreshMissions = ::build
        dialog.setOnDismissListener { refreshMissions = null }
        dialog.show()
    }

    private fun missionMenu(mission: Mission, parent: AlertDialog) {
        val actions = listOf("Rename", "Zoom to", "Export as GeoJSON", "Export as KMZ", "Delete")
        AlertDialog.Builder(activity).setTitle(mission.name).setItems(actions.toTypedArray()) { _, which ->
            when (which) {
                0 -> nameMission(mission)
                1 -> {
                    val points = mission.items.flatMap { item ->
                        when (item) {
                            is MissionSymbol -> listOf(item.point)
                            is MissionGraphic -> item.points
                        }
                    }
                    if (points.isEmpty()) toast("This mission is empty.") else {
                        parent.dismiss()
                        model.setMissionVisible(mission.id, true)
                        goTo(points)
                    }
                }
                2 -> export(setOf(mission.id), false, mission.name)
                3 -> export(setOf(mission.id), true, mission.name)
                4 -> AlertDialog.Builder(activity).setTitle("Delete ${mission.name}?")
                    .setMessage("Its ${mission.items.size} symbols and drawings are removed from this device.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ -> model.deleteMission(mission.id) }.show()
            }
        }.setNegativeButton("Cancel", null).show()
    }

    private fun nameMission(existing: Mission?) {
        val (scroll, content) = form()
        val field = input("Name, such as COA 1", existing?.name, 60)
        content.addView(field)
        val dialog = AlertDialog.Builder(activity).setTitle(if (existing == null) "New mission" else "Rename mission")
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val value = field.text.toString()
                if (existing == null) model.createMission(value) else model.renameMission(existing.id, value)
            }.create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.show()
        field.requestFocus()
    }

    // View helpers.

    private fun px(dp: Int) = (dp * density).roundToInt()

    private fun toast(text: String, long: Boolean = false) =
        Toast.makeText(activity, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    private fun row() = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private fun form(): Pair<ScrollView, LinearLayout> {
        val content = column().apply { setPadding(px(21), px(6), px(21), px(12)) }
        return ScrollView(activity).apply { addView(content) } to content
    }

    private fun txt(content: String, size: Int, color: Int, bold: Boolean = false, mono: Boolean = false) =
        TextView(activity).apply {
            text = content
            textSize = size.toFloat()
            setTextColor(color)
            typeface = Typeface.create(if (mono) "monospace" else "sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun label(text: String) = txt(text, 13, MUTED).apply { setPadding(0, px(9), 0, 0) }

    private fun input(hintText: String, initial: String?, limit: Int) = EditText(activity).apply {
        hint = hintText
        filters = arrayOf(InputFilter.LengthFilter(limit))
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        minHeight = px(48)
        setText(initial.orEmpty())
    }

    private fun check(title: String) = CheckBox(activity).apply {
        text = title
        minHeight = px(48)
        buttonTintList = tint()
    }

    private fun tint() = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(ACCENT, MUTED)
    )

    private fun affiliationPicker(affiliations: List<Affiliation>, ids: List<Int>) = RadioGroup(activity).apply {
        orientation = RadioGroup.HORIZONTAL
        affiliations.forEachIndexed { index, affiliation ->
            addView(RadioButton(activity).apply {
                id = ids[index]
                text = affiliation.title
                minHeight = px(48)
                textSize = 12f
                maxLines = 1
                buttonTintList = tint()
            }, RadioGroup.LayoutParams(-2, -2))

        }
    }

    private fun spinner(labels: List<String>, description: String, onPick: (Int) -> Unit) =
        Spinner(activity, Spinner.MODE_DROPDOWN).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, labels)
                .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            contentDescription = description
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) =
                    onPick(position)

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }

    private fun panel(fill: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = px(radius).toFloat()
        if (stroke != null) setStroke(px(1), stroke)
    }

    private fun controlBackground(filled: Boolean) = RippleDrawable(
        ColorStateList.valueOf(if (filled) 0x31121915 else 0x45CCF584),
        panel(if (filled) ACCENT else 0xF019251D.toInt(), 9, if (filled) null else BORDER),
        null
    )

    private fun iconButton(glyph: Glyph, description: String, filled: Boolean = false, action: () -> Unit) =
        ImageButton(activity).apply {
            tag = glyph
            setImageDrawable(ToolIcon(glyph, if (filled) BACKGROUND else PRIMARY))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(px(11), px(11), px(11), px(11))
            contentDescription = description
            background = controlBackground(filled)
            minimumWidth = px(44)
            minimumHeight = px(44)
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                action()
            }
        }

    private fun textButton(title: String, description: String, action: () -> Unit) = TextView(activity).apply {
        text = title
        contentDescription = description
        gravity = Gravity.CENTER
        textSize = 13f
        maxLines = 2
        setTextColor(PRIMARY)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(px(6), px(4), px(6), px(4))
        background = controlBackground(false)
        isClickable = true
        isFocusable = true
        minimumHeight = px(44)
        setOnClickListener { action() }
    }

    private fun toolParams(last: Boolean = false) = LinearLayout.LayoutParams(px(48), px(48)).apply {
        if (!last) bottomMargin = px(5)
    }

    private companion object {
        val BACKGROUND = 0xFF101713.toInt()
        val BORDER = 0xFF354B3D.toInt()
        val PRIMARY = 0xFFF1F4E9.toInt()
        val MUTED = 0xFFAEBEB1.toInt()
        val ACCENT = 0xFFCCF584.toInt()
    }
}
