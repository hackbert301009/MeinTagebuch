package org.hackbert.lovetagebuch.ui

import android.Manifest
import android.app.Dialog
import android.os.Bundle
import android.text.InputFilter
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.ChipGroup
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.daily.DayWorker
import org.hackbert.lovetagebuch.daily.Notifier
import org.hackbert.lovetagebuch.data.SpecialDay
import org.hackbert.lovetagebuch.data.SpecialDayRepository
import org.hackbert.lovetagebuch.data.SpecialKind
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID

/** Einen besonderen Tag eintragen oder ändern. */
class SpecialDayDialogFragment : DialogFragment() {

    private val dayId: String? get() = arguments?.getString(DAY_ID)
    private var date: LocalDate? = null
    private lateinit var title: EditText
    private lateinit var kinds: ChipGroup
    private lateinit var dateButton: Button
    private lateinit var yearly: MaterialSwitch
    private lateinit var remind: MaterialSwitch

    private val askForNotifications = registerForActivityResult(RequestPermission()) { granted ->
        if (!granted) {
            remind.isChecked = false
            Toast.makeText(requireContext(), R.string.day_remind_denied, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = layoutInflater.inflate(R.layout.dialog_special_day, null)
        title = view.findViewById(R.id.dayTitleInput)
        kinds = view.findViewById(R.id.dayKinds)
        dateButton = view.findViewById(R.id.dayDateButton)
        yearly = view.findViewById(R.id.dayYearly)
        remind = view.findViewById(R.id.dayRemind)
        title.filters = arrayOf(InputFilter.LengthFilter(SpecialDayRepository.MAX_TITLE))
        view.findViewById<TextView>(R.id.dayDialogTitle).setText(if (dayId == null) R.string.day_new else R.string.day_edit)

        dateButton.setOnClickListener { pickDate() }
        // Nur echtes Antippen fragt nach der Erlaubnis, nicht das Wiederherstellen nach dem Drehen.
        remind.setOnClickListener {
            if (remind.isChecked && Notifier.needsPermission(requireContext())) askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (savedInstanceState != null) {
            date = savedInstanceState.getLong(DATE, NO_DATE).takeIf { it != NO_DATE }?.let(LocalDate::ofEpochDay)
        } else {
            load()
        }
        showDate()
        (childFragmentManager.findFragmentByTag(PICKER) as? MaterialDatePicker<*>)?.let(::listen)
        return MaterialAlertDialogBuilder(requireContext())
            .setView(ScrollView(requireContext()).apply { addView(view) })
            .setPositiveButton(R.string.rating_save, null)
            .setNegativeButton(R.string.invite_cancel_button, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { save() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(DATE, date?.toEpochDay() ?: NO_DATE)
    }

    private fun load() {
        val id = dayId ?: return
        lifecycleScope.launch {
            val day = requireContext().app.specialDays.get(id) ?: return@launch dismissAllowingStateLoss()
            title.setText(day.title)
            kinds.check(CHIPS.getValue(day.kind))
            yearly.isChecked = day.yearly
            // Fehlt die Erlaubnis, zeigt der Schalter das auch. Einschalten fragt danach.
            remind.isChecked = day.remind && !Notifier.needsPermission(requireContext())
            date = LocalDate.ofEpochDay(day.epochDay)
            showDate()
        }
    }

    private fun showDate() {
        dateButton.text = date?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)) ?: getString(R.string.day_pick_date)
    }

    private fun pickDate() {
        if (childFragmentManager.isStateSaved || childFragmentManager.findFragmentByTag(PICKER) != null) return
        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(R.string.day_pick_date)
            .setSelection(EntryDays.toPicker(date ?: LocalDate.now()))
            .build()
        listen(picker)
        picker.show(childFragmentManager, PICKER)
    }

    private fun listen(picker: MaterialDatePicker<*>) {
        picker.addOnPositiveButtonClickListener { millis ->
            if (millis is Long) {
                date = EntryDays.fromPicker(millis)
                showDate()
            }
        }
    }

    private fun save() {
        val picked = date ?: return pickDate()
        val app = requireContext().app
        val day = SpecialDay(
            id = dayId ?: UUID.randomUUID().toString(),
            kind = CHIPS.entries.first { it.value == kinds.checkedChipId }.key,
            title = title.text.toString(),
            epochDay = picked.toEpochDay(),
            yearly = yearly.isChecked,
            remind = remind.isChecked
        )
        app.scope.launch {
            app.specialDays.save(day)
            DayWorker.schedule(app)
        }
        dismiss()
    }

    companion object {
        private const val DAY_ID = "day_id"
        private const val DATE = "date"
        private const val NO_DATE = Long.MIN_VALUE
        private const val TAG = "special_day"
        private const val PICKER = "date_picker"
        private val CHIPS = mapOf(
            SpecialKind.TOGETHER to R.id.kindTogether,
            SpecialKind.BIRTHDAY to R.id.kindBirthday,
            SpecialKind.OTHER to R.id.kindOther
        )

        fun show(activity: FragmentActivity, dayId: String?) {
            val manager = activity.supportFragmentManager
            if (manager.isStateSaved || manager.findFragmentByTag(TAG) != null) return
            SpecialDayDialogFragment().apply { arguments = Bundle().apply { putString(DAY_ID, dayId) } }.show(manager, TAG)
        }
    }
}
