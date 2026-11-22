package app.olaunchercf.ui

import SettingsTheme
import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.appcompat.app.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import app.olaunchercf.MainViewModel
import app.olaunchercf.R
import app.olaunchercf.data.Constants
import app.olaunchercf.data.Constants.Action
import app.olaunchercf.data.Constants.AppDrawerFlag
import app.olaunchercf.data.Constants.Theme.*
import app.olaunchercf.data.Prefs
import app.olaunchercf.databinding.FragmentSettingsBinding
import app.olaunchercf.helper.*
import app.olaunchercf.listener.DeviceAdmin
import app.olaunchercf.ui.compose.SettingsComposable.SettingsAppSelector
import app.olaunchercf.ui.compose.SettingsComposable.SettingsArea
import app.olaunchercf.ui.compose.SettingsComposable.SettingsGestureItem
import app.olaunchercf.ui.compose.SettingsComposable.SettingsItem
import app.olaunchercf.ui.compose.SettingsComposable.SettingsNumberItem
import app.olaunchercf.ui.compose.SettingsComposable.SettingsToggle
import app.olaunchercf.ui.compose.SettingsComposable.SettingsTopView
import app.olaunchercf.ui.compose.SettingsComposable.SettingsTwoButtonRow
import app.olaunchercf.ui.compose.SettingsComposable.SimpleTextButton

import java.util.Calendar

class SettingsFragment : Fragment() {

    private lateinit var prefs: Prefs
    private lateinit var viewModel: MainViewModel
    private lateinit var deviceManager: DevicePolicyManager
    private lateinit var componentName: ComponentName

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private val offset = 5

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) showToastLong(requireContext(), getString(R.string.weather_no_permission))
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) showToastLong(requireContext(), getString(R.string.notification_permission_needed))
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        prefs = Prefs(requireContext())
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.testView.setContent {

            val isDark = when (prefs.appTheme) {
                Light -> false
                Dark -> true
                System -> isSystemInDarkTheme()
            }

            SettingsTheme(isDark) {
                Settings((prefs.textSize - offset).sp)
            }
        }
    }

    @Composable
    private fun Settings(fontSize: TextUnit = TextUnit.Unspecified) {
        val selected = remember { mutableStateOf("") }
        /*val fs = remember { mutableStateOf(fontSize) }

        val titleFs = if (fs.value.isSpecified) {
            (fs.value.value * 2).sp
        } else fs.value

        val iconFs = if (fs.value.isSpecified) {
            (fs.value.value * 1.5).sp
        } else fs.value */

        val changeLauncherText = if (isOlauncherDefault(requireContext())) {
            R.string.change_default_launcher
        } else {
           R.string.set_as_default_launcher
        }

        Column {
            SettingsTopView {
                SimpleTextButton(stringResource(R.string.hidden_apps) ) {
                    showHiddenApps()
                }
                SimpleTextButton(stringResource(changeLauncherText) ) {
                    resetDefaultLauncher(requireContext())
                }
            }
            SettingsArea(
                title = stringResource(R.string.focus),
                selected = selected,
                items = arrayOf(
                    { _, onChange ->
                        SettingsToggle(
                            title = stringResource(R.string.allowlist_mode),
                            onChange = onChange,
                            state = remember { mutableStateOf(prefs.allowlistMode) },
                        ) { toggleAllowlistMode() }
                    },
                    { _, _ ->
                        SettingsAppSelector(
                            title = stringResource(R.string.allowed_apps),
                            currentSelection = remember { mutableStateOf(prefs.allowedApps.size.toString()) },
                            active = true,
                            onClick = { selectApps(AppDrawerFlag.AllowedApps) },
                        )
                    },
                    { _, onChange ->
                        SettingsToggle(
                            title = stringResource(R.string.sleep_other_apps),
                            onChange = onChange,
                            state = remember { mutableStateOf(prefs.sleepOtherApps) },
                        ) { toggleSleepOtherApps() }
                    },
                    { _, _ ->
                        SettingsAppSelector(
                            title = stringResource(R.string.delayed_apps),
                            currentSelection = remember { mutableStateOf(prefs.delayedApps.size.toString()) },
                            active = true,
                            onClick = { selectApps(AppDrawerFlag.DelayedApps) },
                        )
                    },
                    { open, onChange ->
                        SettingsItem(
                            title = stringResource(R.string.usage_alert),
                            open = open,
                            onChange = onChange,
                            currentSelection = remember { mutableStateOf(Constants.UsageAlert.fromMinutes(prefs.usageAlertMinutes)) },
                            values = Constants.UsageAlert.values(),
                            onSelect = { alert -> setUsageAlert(alert) }
                        )
                    },
                )
            )
            SettingsArea(
                title = stringResource(R.string.appearance),
                selected = selected,
                items = arrayOf(
                    { _, onChange ->
                        SettingsToggle(
                            title = stringResource(R.string.status_bar),
                            onChange = onChange,
                            state = remember { mutableStateOf(prefs.showStatusBar) },
                        ) { toggleStatusBar() }
                    },
                    { open, onChange ->
                        SettingsItem(
                            title = stringResource(R.string.theme_mode),
                            open = open,
                            onChange = onChange,
                            currentSelection = remember { mutableStateOf(prefs.appTheme) },
                            values = arrayOf(System, Light, Dark),
                            onSelect = { j -> setTheme(j) }
                        )
                    },
                    { open, onChange ->
                        SettingsItem(
                            open = open,
                            onChange = onChange,
                            title = stringResource(R.string.app_language),
                            currentSelection = remember { mutableStateOf(prefs.language) },
                            values = Constants.Language.values(),
                            onSelect = { j -> setLang(j) }
                        )
                    },
                    { open, onChange ->
                        SettingsNumberItem(
                            title = stringResource(R.string.app_text_size),
                            open = open,
                            onChange = onChange,
                            currentSelection = remember { mutableStateOf(prefs.textSize) },
                            min = Constants.TEXT_SIZE_MIN,
                            max = Constants.TEXT_SIZE_MAX,
                            onValueChange = { },
                            onSelect = { f -> setTextSize(f) }
                        )
                    }
                )
            )
            SettingsArea(title = stringResource(R.string.behavior),
                selected = selected,
                items = arrayOf(
                    { _, onChange ->
                        SettingsToggle(
                            title = stringResource(R.string.auto_show_keyboard),
                            onChange = onChange,
                            state = remember { mutableStateOf(prefs.autoShowKeyboard) },
                        ) { toggleKeyboardText() }
                    },
                    { _, onChange ->
                        SettingsToggle(
                            title = stringResource(R.string.auto_open_apps),
                            onChange = onChange,
                            state = remember { mutableStateOf(prefs.autoOpenApp) },
                        ) { toggleAutoOpenApp() }
                    },
                )
            )
            SettingsArea(title = stringResource(R.string.homescreen),
                selected = selected,
                items = arrayOf(
                    { open, onChange ->
                        SettingsNumberItem(
                            title = stringResource(R.string.apps_on_home_screen),
                            open = open,
                            onChange = onChange,
                            currentSelection = remember { mutableStateOf(prefs.homeAppsNum) },
                            min = 0,
                            max = Constants.MAX_HOME_APPS,
                            onSelect = { j -> updateHomeAppsNum(j) }
                        )
                    },
                    { _, onChange ->
                        SettingsToggle(
                            title = stringResource(R.string.show_time),
                            onChange = onChange,
                            state = remember { mutableStateOf(prefs.showTime) }
                        ) { toggleShowTime() }
                    },
                    { _, onChange ->
                        SettingsToggle(
                            title = stringResource(R.string.show_date),
                            onChange = onChange,
                            state = remember { mutableStateOf(prefs.showDate) }
                        ) { toggleShowDate() }
                    },
                    { _, onChange ->
                        SettingsToggle(
                            title = stringResource(R.string.show_weather),
                            onChange = onChange,
                            state = remember { mutableStateOf(prefs.showWeather) }
                        ) { toggleShowWeather() }
                    },
                    { _, _ ->
                        val city = remember { mutableStateOf(prefs.weatherCity) }
                        val label = city.value.ifEmpty { stringResource(R.string.weather_current_location) }
                        SettingsAppSelector(
                            title = stringResource(R.string.weather_city),
                            currentSelection = mutableStateOf(label),
                            active = prefs.showWeather,
                            onClick = { askWeatherCity(city) },
                        )
                    },
                    { _, onChange ->
                        SettingsToggle(
                            title = stringResource(R.string.show_screen_time),
                            onChange = onChange,
                            state = remember { mutableStateOf(prefs.showScreenTime) }
                        ) { toggleShowScreenTime() }
                    },
                    { _, _ ->
                        val count = remember { mutableStateOf(Checklist.items(prefs).size) }
                        SettingsAppSelector(
                            title = stringResource(R.string.checklist),
                            currentSelection = mutableStateOf(
                                if (count.value == 0) stringResource(R.string.off)
                                else stringResource(R.string.checklist_count, count.value)
                            ),
                            active = count.value > 0,
                            onClick = { editChecklist(count) },
                        )
                    },
                    { _, _ ->
                        val dday = remember { mutableStateOf(DDay.label(prefs)) }
                        SettingsAppSelector(
                            title = stringResource(R.string.dday),
                            currentSelection = dday,
                            active = dday.value.isNotEmpty(),
                            onClick = { pickDday(dday) },
                        )
                    },
                    { _, onChange ->
                        SettingsToggle(
                            title = stringResource(R.string.lock_home_apps),
                            onChange = onChange,
                            state = remember { mutableStateOf(prefs.homeLocked) }
                        ) { prefs.homeLocked = !prefs.homeLocked }
                    },
                    { _, onChange ->
                        SettingsToggle(
                            title = stringResource(R.string.extend_home_apps_area),
                            onChange = onChange,
                            state = remember { mutableStateOf(prefs.extendHomeAppsArea) }
                        ) { prefs.extendHomeAppsArea = !prefs.extendHomeAppsArea }
                    },
                )
            )
            SettingsArea(title = stringResource(R.string.alignment),
                selected = selected,
                items = arrayOf(
                    { open, onChange ->
                        SettingsItem(
                            title = stringResource(R.string.home_alignment),
                            open = open,
                            onChange = onChange,
                            currentSelection = remember { mutableStateOf(prefs.homeAlignment) },
                            values = arrayOf(Constants.Gravity.Left, Constants.Gravity.Center, Constants.Gravity.Right),
                            onSelect = { gravity -> setHomeAlignment(gravity) }
                        )
                    },
                    { _, onChange ->
                        SettingsToggle(
                            title = stringResource(R.string.home_alignment_bottom),
                            onChange = onChange,
                            state = remember { mutableStateOf(prefs.homeAlignmentBottom) }
                        ) { toggleHomeAppsBottom() }
                    },
                    { open, onChange ->
                        SettingsItem(
                            title = stringResource(R.string.clock_alignment),
                            open = open,
                            onChange = onChange,
                            currentSelection = remember { mutableStateOf(prefs.clockAlignment) },
                            values = arrayOf(Constants.Gravity.Left, Constants.Gravity.Center, Constants.Gravity.Right),
                            onSelect = { gravity -> setClockAlignment(gravity) }
                        )
                    },
                    { open, onChange ->
                        SettingsItem(
                            title = stringResource(R.string.drawer_alignment),
                            open = open,
                            onChange = onChange,
                            currentSelection = remember { mutableStateOf(prefs.drawerAlignment) },
                            values = arrayOf(Constants.Gravity.Left, Constants.Gravity.Center, Constants.Gravity.Right),
                            onSelect = { j -> viewModel.updateDrawerAlignment(j) }
                        )
                    },
                )
            )
            SettingsArea(title = stringResource(R.string.gestures),
                selected = selected,
                items = arrayOf(
                    { open, onChange ->
                        SettingsGestureItem(
                            title = stringResource(R.string.swipe_left_app),
                            open = open,
                            onChange = onChange,
                            currentAction = prefs.swipeLeftAction,
                            onSelect = { j -> updateGesture(AppDrawerFlag.SetSwipeLeft, j) },
                            appLabel = prefs.appSwipeLeft.appLabel.ifEmpty { "Camera" },
                        )
                    },
                    { open, onChange ->
                        SettingsGestureItem(
                            title = stringResource(R.string.swipe_right_app),
                            open = open,
                            onChange = onChange,
                            currentAction = prefs.swipeRightAction,
                            onSelect = { j -> updateGesture(AppDrawerFlag.SetSwipeRight, j) },
                            appLabel = prefs.appSwipeRight.appLabel.ifEmpty { "Phone" },
                        )
                    },
                    { open, onChange ->
                        SettingsGestureItem(
                            title = stringResource(R.string.swipe_up_app),
                            open = open,
                            onChange = onChange,
                            currentAction = prefs.swipeUpAction,
                            onSelect = { j -> updateGesture(AppDrawerFlag.SetSwipeUp, j) },
                            appLabel = prefs.appSwipeUp.appLabel,
                        )
                    },
                    { open, onChange ->
                        SettingsGestureItem(
                            title = stringResource(R.string.swipe_down_app),
                            open = open,
                            onChange = onChange,
                            currentAction = prefs.swipeDownAction,
                            onSelect = { j -> updateGesture(AppDrawerFlag.SetSwipeDown, j) },
                            appLabel = prefs.appSwipeDown.appLabel,
                        )
                    },
                    { open, onChange ->
                        SettingsGestureItem(
                            title = stringResource(R.string.clock_click_app),
                            open = open,
                            onChange = onChange,
                            currentAction = prefs.clickClockAction,
                            onSelect = { j -> updateGesture(AppDrawerFlag.SetClickClock, j) },
                            appLabel = prefs.appClickClock.appLabel.ifEmpty { "Clock" },
                        )
                    },
                    { open, onChange ->
                        SettingsGestureItem(
                            title = stringResource(R.string.date_click_app),
                            open = open,
                            onChange = onChange,
                            currentAction = prefs.clickDateAction,
                            onSelect = { j -> updateGesture(AppDrawerFlag.SetClickDate, j) },
                            appLabel = prefs.appClickDate.appLabel.ifEmpty { "Calendar" },
                        )
                    },
                    { open, onChange ->
                        SettingsGestureItem(
                            title = stringResource(R.string.double_tap),
                            open = open,
                            onChange = onChange,
                            currentAction = prefs.doubleTapAction,
                            onSelect = { j -> updateGesture(AppDrawerFlag.SetDoubleTap, j) },
                            appLabel = prefs.appDoubleTap.appLabel
                        )
                    }
                )
            )
            SettingsArea(title = getString(R.string.backup),
                selected = selected,
                items = arrayOf(
                    { _, _ ->
                        SettingsTwoButtonRow(
                            firstButtonText = getString(R.string.load_backup),
                            secondButtonText = getString(R.string.store_backup),
                            firstButtonAction = { loadFile(requireActivity()) },
                            secondButtonAction = { storeFile(requireActivity()) },
                        )
                    }
                )
            )

        }
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)
        prefs = Prefs(requireContext())
        viewModel = activity?.run {
            ViewModelProvider(this).get(MainViewModel::class.java)
        } ?: throw Exception("Invalid Activity")

        viewModel.isOlauncherDefault()

        deviceManager = context?.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        componentName = ComponentName(requireContext(), DeviceAdmin::class.java)
        checkAdminPermission()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun setHomeAlignment(gravity: Constants.Gravity) {
        prefs.homeAlignment = gravity
        viewModel.updateHomeAppsAlignment(gravity, prefs.homeAlignmentBottom)
    }

    private fun toggleHomeAppsBottom() {
        val onBottom  = !prefs.homeAlignmentBottom

        prefs.homeAlignmentBottom = onBottom
        viewModel.updateHomeAppsAlignment(prefs.homeAlignment, onBottom)
    }

    private fun setClockAlignment(gravity: Constants.Gravity) {
        prefs.clockAlignment = gravity
        viewModel.updateClockAlignment(gravity)
    }

    private fun toggleStatusBar() {
        val showStatusbar = !prefs.showStatusBar
        prefs.showStatusBar = showStatusbar
        if (showStatusbar) showStatusBar(requireActivity()) else hideStatusBar(requireActivity())
    }

    private fun toggleShowDate() {
        prefs.showDate = !prefs.showDate
        viewModel.setShowDate(prefs.showDate)
    }

    private fun toggleShowTime() {
        prefs.showTime = !prefs.showTime
        viewModel.setShowTime(prefs.showTime)
    }

    private fun toggleAllowlistMode() {
        prefs.allowlistMode = !prefs.allowlistMode
        if (prefs.allowlistMode) {
            if (prefs.allowedApps.isEmpty()) showToastLong(requireContext(), getString(R.string.allowlist_empty_hint))
            requireAccessibilityService()
        }
    }

    private fun toggleSleepOtherApps() {
        prefs.sleepOtherApps = !prefs.sleepOtherApps
        if (prefs.sleepOtherApps) {
            if (prefs.allowedApps.isEmpty()) showToastLong(requireContext(), getString(R.string.allowlist_empty_hint))
            requireAccessibilityService()
        }
    }

    private fun selectApps(flag: AppDrawerFlag) {
        viewModel.getAppList(showHiddenApps = true)
        findNavController().navigate(
            R.id.action_settingsFragment_to_appListFragment,
            bundleOf("flag" to flag.toString())
        )
    }

    private fun setUsageAlert(alert: Constants.UsageAlert) {
        prefs.usageAlertMinutes = alert.minutes
        if (alert != Constants.UsageAlert.Off) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            requireAccessibilityService()
        }
        ActionService.instance()?.restartUsageTimer()
    }

    // blocking apps and usage alerts run in the accessibility service
    private fun requireAccessibilityService() {
        if (ActionService.instance() == null) {
            showToastLong(requireContext(), getString(R.string.accessibility_required))
            openAccessibilitySettings(requireContext())
        }
    }

    // pick a date, then a name; the name dialog can also turn the D-day off
    private fun pickDday(state: MutableState<String>) {
        val current = DDay.parse(prefs.ddayDate) ?: Calendar.getInstance()
        DatePickerDialog(
            requireContext(),
            { _, year, month, day ->
                askDdayTitle(DDay.format(year, month, day), state)
            },
            current.get(Calendar.YEAR),
            current.get(Calendar.MONTH),
            current.get(Calendar.DAY_OF_MONTH),
        ).apply {
            if (prefs.ddayDate.isNotEmpty()) {
                setButton(DatePickerDialog.BUTTON_NEUTRAL, getString(R.string.dday_remove)) { _, _ ->
                    prefs.ddayDate = ""
                    prefs.ddayTitle = ""
                    state.value = ""
                }
            }
        }.show()
    }

    private fun askDdayTitle(date: String, state: MutableState<String>) {
        val input = EditText(requireContext()).apply {
            setText(prefs.ddayTitle)
            hint = getString(R.string.dday_title_hint)
            setSingleLine()
        }
        val container = FrameLayout(requireContext()).apply {
            val padding = dp2px(resources, 20)
            setPadding(padding, padding / 2, padding, 0)
            addView(input)
        }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.dday_title)
            .setView(container)
            .setPositiveButton(R.string.save) { _, _ ->
                prefs.ddayDate = date
                prefs.ddayTitle = input.text.toString().trim()
                state.value = DDay.label(prefs)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun toggleShowScreenTime() {
        prefs.showScreenTime = !prefs.showScreenTime
        if (prefs.showScreenTime && !ScreenTime.hasPermission(requireContext())) {
            showToastLong(requireContext(), getString(R.string.screen_time_permission_hint))
            ScreenTime.openPermissionSettings(requireContext())
        }
    }

    // one item per line
    private fun editChecklist(count: MutableState<Int>) {
        val input = EditText(requireContext()).apply {
            setText(Checklist.items(prefs).joinToString("\n"))
            hint = getString(R.string.checklist_hint)
            minLines = 4
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
        }
        val container = FrameLayout(requireContext()).apply {
            val padding = dp2px(resources, 20)
            setPadding(padding, padding / 2, padding, 0)
            addView(input)
        }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.checklist)
            .setMessage(R.string.checklist_message)
            .setView(container)
            .setPositiveButton(R.string.save) { _, _ ->
                Checklist.setItems(prefs, input.text.toString())
                count.value = Checklist.items(prefs).size
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // empty = use the device location
    private fun askWeatherCity(state: MutableState<String>) {
        val input = EditText(requireContext()).apply {
            setText(prefs.weatherCity)
            hint = getString(R.string.weather_city_hint)
            setSingleLine()
        }
        val container = FrameLayout(requireContext()).apply {
            val padding = dp2px(resources, 20)
            setPadding(padding, padding / 2, padding, 0)
            addView(input)
        }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.weather_city)
            .setView(container)
            .setPositiveButton(R.string.save) { _, _ ->
                prefs.weatherCity = input.text.toString().trim()
                prefs.weatherText = ""
                prefs.weatherUpdatedMinutes = 0
                state.value = prefs.weatherCity
                if (prefs.weatherCity.isEmpty() && !Weather.hasLocationPermission(requireContext()))
                    locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun toggleShowWeather() {
        prefs.showWeather = !prefs.showWeather
        viewModel.setShowWeather(prefs.showWeather)
        if (prefs.showWeather) {
            prefs.weatherUpdatedMinutes = 0 // refresh as soon as the home screen is shown
            if (prefs.weatherCity.isEmpty() && !Weather.hasLocationPermission(requireContext()))
                locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }

    private fun showHiddenApps() {
        viewModel.getHiddenApps()
        findNavController().navigate(
            R.id.action_settingsFragment_to_appListFragment,
            bundleOf("flag" to AppDrawerFlag.HiddenApps.toString())
        )
    }

    private fun checkAdminPermission() {
        val isAdmin: Boolean = deviceManager.isAdminActive(componentName)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P)
            prefs.lockModeOn = isAdmin
    }

    private fun updateHomeAppsNum(homeAppsNum: Int) {
        prefs.homeAppsNum = homeAppsNum
        viewModel.homeAppsCount.value = homeAppsNum
    }

    private fun toggleKeyboardText() {
        prefs.autoShowKeyboard = !prefs.autoShowKeyboard
    }

    private fun toggleAutoOpenApp() {
        prefs.autoOpenApp = !prefs.autoOpenApp
    }

    private fun setTheme(appTheme: Constants.Theme) {
        // if (AppCompatDelegate.getDefaultNightMode() == appTheme) return // TODO find out what this did
        prefs.appTheme = appTheme
        requireActivity().recreate()
    }

    private fun setLang(lang_int: Constants.Language) {

        prefs.language = lang_int
        requireActivity().recreate()
    }
    private fun setTextSize(size: Int) {
        prefs.textSize = size
    }

    private fun updateGesture(flag: AppDrawerFlag, action: Action) {
        when (flag) {
            AppDrawerFlag.SetSwipeLeft -> prefs.swipeLeftAction = action
            AppDrawerFlag.SetSwipeRight -> prefs.swipeRightAction = action
            AppDrawerFlag.SetSwipeUp -> prefs.swipeUpAction = action
            AppDrawerFlag.SetSwipeDown -> prefs.swipeDownAction = action
            AppDrawerFlag.SetClickClock -> prefs.clickClockAction = action
            AppDrawerFlag.SetClickDate -> prefs.clickDateAction = action
            AppDrawerFlag.SetDoubleTap -> prefs.doubleTapAction = action
            AppDrawerFlag.SetHomeApp,
                AppDrawerFlag.AllowedApps,
                AppDrawerFlag.DelayedApps,
                AppDrawerFlag.HiddenApps,
                AppDrawerFlag.LaunchApp -> {}
        }

        when(action) {
            Action.OpenApp -> {
                viewModel.getAppList()
                findNavController().navigate(
                    R.id.action_settingsFragment_to_appListFragment,
                    bundleOf("flag" to flag.toString())
                )
            }
            else -> {}
        }
    }
}
