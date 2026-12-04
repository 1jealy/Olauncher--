package app.olaunchercf.ui

import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.graphics.Paint
import android.os.Vibrator
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.core.view.children
import androidx.core.view.size
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import app.olaunchercf.MainViewModel
import app.olaunchercf.R
import app.olaunchercf.data.AppModel
import app.olaunchercf.data.Constants.Action
import app.olaunchercf.data.Constants.AppDrawerFlag
import app.olaunchercf.data.Prefs
import app.olaunchercf.databinding.FragmentHomeBinding
import app.olaunchercf.helper.*
import app.olaunchercf.listener.OnSwipeTouchListener
import app.olaunchercf.listener.ViewSwipeTouchListener
import kotlinx.coroutines.launch
import java.util.Locale


class HomeFragment : Fragment(), View.OnClickListener, View.OnLongClickListener {

    private lateinit var prefs: Prefs
    private lateinit var viewModel: MainViewModel
    private lateinit var deviceManager: DevicePolicyManager
    private lateinit var vibrator: Vibrator

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private var weatherLoading = false

    // refreshes the D-day and the checklist when the date changes while the home screen is open
    private val dateChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (_binding == null) return
            updateDday()
            updateChecklist()
            updateScreenTime()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)

        val view = binding.root
        prefs = Prefs(requireContext())

        if (prefs.firstSettingsOpen()) {
            binding.firstRunTips.visibility = View.VISIBLE
            binding.setDefaultLauncher.visibility = View.GONE
        }

        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)


        viewModel = activity?.run {
            ViewModelProvider(this)[MainViewModel::class.java]
        } ?: throw Exception("Invalid Activity")

        deviceManager = context?.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        vibrator = context?.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator

        initObservers()

        initSwipeTouchListener()
        initClickListeners()

        // shrink the home apps when they do not fit, instead of cutting them off
        binding.homeAppsLayout.addOnLayoutChangeListener { v, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) v.post { fitHomeApps() }
        }

        // keep the home apps below the clock, date and checklist
        val minTop = dp2px(resources, 112)
        binding.dateTimeLayout.addOnLayoutChangeListener { v, _, _, _, bottom, _, _, _, _ ->
            val top = maxOf(minTop, bottom + dp2px(resources, 16))
            val apps = binding.homeAppsLayout
            if (apps.paddingTop != top) v.post {
                _binding?.homeAppsLayout?.setPadding(apps.paddingLeft, top, apps.paddingRight, apps.paddingBottom)
                fitHomeApps()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (prefs.showStatusBar) showStatusBar(requireActivity()) else hideStatusBar(requireActivity())

        binding.clock.textSize = prefs.textSize * 2.5f
        binding.date.textSize = prefs.textSize.toFloat()
        binding.weather.textSize = prefs.textSize.toFloat()
        binding.dday.textSize = prefs.textSize.toFloat()
        binding.screenTime.textSize = prefs.textSize.toFloat()
        setDateFormat()
        updateDday()
        updateChecklist()

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        requireContext().registerReceiver(dateChangeReceiver, filter)
    }

    override fun onStop() {
        try { requireContext().unregisterReceiver(dateChangeReceiver) } catch (_: Exception) { }
        super.onStop()
    }

    private fun updateScreenTime() {
        if (!prefs.showScreenTime) {
            binding.screenTime.visibility = View.GONE
            return
        }
        binding.screenTime.visibility = View.VISIBLE
        val context = requireContext().applicationContext
        lifecycleScope.launch {
            val millis = ScreenTime.todayMillis(context)
            _binding?.screenTime?.text = if (millis == null) context.getString(R.string.screen_time_no_permission)
            else ScreenTime.format(context, millis)
        }
    }

    private fun updateChecklist() {
        val layout = binding.checklistLayout
        layout.removeAllViews()
        val items = Checklist.items(prefs)
        layout.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        if (items.isEmpty()) return

        val done = Checklist.done(prefs)
        for (item in items) {
            val checked = item in done
            val view = layoutInflater.inflate(R.layout.home_app_button, layout, false) as TextView
            view.apply {
                id = View.NO_ID
                text = getString(if (checked) R.string.checklist_item_done else R.string.checklist_item_todo, item)
                textSize = prefs.textSize.toFloat()
                val padding = dp2px(resources, 4)
                setPadding(paddingLeft, padding, paddingRight, padding)
                gravity = binding.dateTimeLayout.gravity
                alpha = if (checked) 0.5f else 1f
                paintFlags = if (checked) paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                else paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener {
                    Checklist.toggle(prefs, item)
                    updateChecklist()
                }
            }
            layout.addView(view)
        }
    }

    private fun updateDday() {
        val label = DDay.label(prefs)
        binding.dday.text = label
        binding.dday.visibility = if (label.isEmpty()) View.GONE else View.VISIBLE
    }

    // date is shown as month, day, weekday
    private fun setDateFormat() {
        @Suppress("DEPRECATION")
        val language = resources.configuration.locale?.language ?: Locale.getDefault().language
        val pattern = if (language == "ko") "M월 d일 EEEE" else "MMM d, EEE"
        binding.date.format12Hour = pattern
        binding.date.format24Hour = pattern
    }

    private fun updateWeather(force: Boolean = false) {
        if (!prefs.showWeather) return
        val context = requireContext().applicationContext

        binding.weather.text = prefs.weatherText.ifEmpty { getString(R.string.weather_loading) }
        if (!force && !Weather.isStale(prefs)) return
        if (weatherLoading) return

        weatherLoading = true
        lifecycleScope.launch {
            val result = Weather.load(context, prefs)
            weatherLoading = false
            when (result) {
                is Weather.Result.Success -> {
                    prefs.weatherText = result.text
                    prefs.weatherUpdatedMinutes = Weather.nowMinutes()
                    _binding?.weather?.text = result.text
                }
                is Weather.Result.Failure -> {
                    // keep showing the last weather if there is one, otherwise say what went wrong
                    val message = context.getString(result.message)
                    if (prefs.weatherText.isEmpty()) _binding?.weather?.text = message
                    else if (force) showToastShort(context, message)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()

        // only show "set as default"-button if tips are GONE
        if (binding.firstRunTips.visibility == View.GONE) {
            binding.setDefaultLauncher.visibility =
                if (isOlauncherDefault(requireContext())) View.GONE else View.VISIBLE
        }
        updateWeather()
        updateDday()
        updateChecklist()
        updateScreenTime()
    }

    override fun onClick(view: View) {
        when (view.id) {
            R.id.clock -> {
                when (val action = prefs.clickClockAction) {
                    Action.OpenApp -> openClickClockApp()
                    else -> handleOtherAction(action)
                }
            }
            R.id.date -> {
                when (val action = prefs.clickDateAction) {
                    Action.OpenApp -> openClickDateApp()
                    else -> handleOtherAction(action)
                }
            }
            R.id.setDefaultLauncher -> viewModel.resetDefaultLauncherApp(requireContext())
            R.id.weather -> updateWeather(force = true)
            R.id.screenTime -> if (!ScreenTime.hasPermission(requireContext())) ScreenTime.openPermissionSettings(requireContext())
            else -> {
                try { // Launch app
                    val appLocation = view.id.toString().toInt()
                    homeAppClicked(appLocation)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    override fun onLongClick(view: View): Boolean {
        if (prefs.homeLocked) return true

        val n = view.id
        val name = prefs.getHomeAppModel(n).appLabel
        showAppList(AppDrawerFlag.SetHomeApp, name.isNotEmpty(), n)
        return true
    }

    private fun initSwipeTouchListener() {
        val context = requireContext()
        binding.touchArea.setOnTouchListener(getHomeScreenGestureListener(context))
    }

    private fun initClickListeners() {
        binding.clock.setOnClickListener(this)
        binding.date.setOnClickListener(this)
        binding.setDefaultLauncher.setOnClickListener(this)
        binding.weather.setOnClickListener(this)
        binding.screenTime.setOnClickListener(this)
    }

    private fun initObservers() {
        with(viewModel) {
            clockAlignment.observe(viewLifecycleOwner) { gravity ->
                binding.dateTimeLayout.gravity = gravity.value()
            }
            homeAppsAlignment.observe(viewLifecycleOwner) { (gravity, onBottom) ->
                val horizontalAlignment = if (onBottom) Gravity.BOTTOM else Gravity.CENTER_VERTICAL
                binding.homeAppsLayout.gravity = gravity.value() or horizontalAlignment

                binding.homeAppsLayout.children.forEach { view ->
                    (view as TextView).gravity = gravity.value()
                }
            }
            homeAppsCount.observe(viewLifecycleOwner) {
                updateAppCount(it)
            }
            showTime.observe(viewLifecycleOwner) {
                binding.clock.visibility = if (it) View.VISIBLE else View.GONE
            }
            showDate.observe(viewLifecycleOwner) {
                binding.date.visibility = if (it) View.VISIBLE else View.GONE
            }
            showWeather.observe(viewLifecycleOwner) {
                binding.weather.visibility = if (it) View.VISIBLE else View.GONE
                if (it) updateWeather()
            }
        }
    }

    private fun homeAppClicked(location: Int) {
        if (prefs.getAppName(location).isEmpty()) showLongPressToast()
        else launchApp(prefs.getHomeAppModel(location))
    }

    private fun launchApp(appModel: AppModel) {
        viewModel.selectedApp(appModel, AppDrawerFlag.LaunchApp)
    }

    private fun showAppList(flag: AppDrawerFlag, showHiddenApps: Boolean = false, n: Int = 0) {
        viewModel.getAppList(showHiddenApps)
        lifecycleScope.launch {
            try {
                findNavController().navigate(
                    R.id.action_mainFragment_to_appListFragment,
                    bundleOf("flag" to flag.toString(), "n" to n)
                )
            } catch (e: Exception) {
                findNavController().navigate(
                    R.id.appListFragment,
                    bundleOf("flag" to flag.toString())
                )
                e.printStackTrace()
            }
        }
    }

    private fun openSwipeRightApp() {
        if (prefs.appSwipeRight.appPackage.isNotEmpty())
            launchApp(prefs.appSwipeRight)
        else openDialerApp(requireContext())
    }

    private fun openSwipeDownApp() {
        if (prefs.appSwipeDown.appPackage.isNotEmpty())
            launchApp(prefs.appSwipeDown)
        else openDialerApp(requireContext())
    }

    private fun openSwipeUpApp() {
        if (prefs.appSwipeUp.appPackage.isNotEmpty())
            launchApp(prefs.appSwipeUp)
        else showAppList(AppDrawerFlag.LaunchApp)
    }

    private fun openClickClockApp() {
        if (prefs.appClickClock.appPackage.isNotEmpty())
            launchApp(prefs.appClickClock)
        else openAlarmApp(requireContext())
    }

    private fun openClickDateApp() {
        if (prefs.appClickDate.appPackage.isNotEmpty())
            launchApp(prefs.appClickDate)
        else openCalendar(requireContext())
    }

    private fun openSwipeLeftApp() {
        if (prefs.appSwipeLeft.appPackage.isNotEmpty())
            launchApp(prefs.appSwipeLeft)
        else openCameraApp(requireContext())
    }

    private fun openDoubleTapApp() {
        if (prefs.appDoubleTap.appPackage.isNotEmpty())
            launchApp(prefs.appDoubleTap)
        else openCameraApp(requireContext())
    }

    // This function handles all swipe actions that a independent of the actual swipe direction
    @SuppressLint("NewApi")
    private fun handleOtherAction(action: Action) {
        when(action) {
            Action.ShowNotification -> expandNotificationDrawer(requireContext())
            Action.LockScreen -> lockPhone()
            Action.ShowAppList -> showAppList(AppDrawerFlag.LaunchApp)
            Action.OpenApp -> {} // this should be handled in the respective onSwipe[Down,Right,Left] functions
            Action.OpenQuickSettings -> expandQuickSettings(requireContext())
            Action.ShowRecents -> initActionService(requireContext())?.showRecents()
            Action.Disabled -> {}
        }
    }

    private fun lockPhone() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val actionService = ActionService.instance()
            if (actionService != null) {
                actionService.lockScreen()
            } else {
                openAccessibilitySettings(requireContext())
            }
        } else {
            requireActivity().runOnUiThread {
                try {
                    deviceManager.lockNow()
                } catch (e: SecurityException) {
                    showToastLong(requireContext(), "App does not have the permission to lock the device")
                } catch (e: Exception) {
                    showToastLong(requireContext(), "Olauncher failed to lock device.\nPlease check your app settings.")
                    prefs.lockModeOn = false
                }
            }
        }
    }

    private fun showLongPressToast() = showToastShort(requireContext(), "Long press to select app")

    private fun textOnClick(view: View) = onClick(view)

    private fun textOnLongClick(view: View) = onLongClick(view)

    private fun getHomeScreenGestureListener(context: Context): View.OnTouchListener {
        return object : OnSwipeTouchListener(context) {
            override fun onSwipeLeft() {
                super.onSwipeLeft()
                when(val action = prefs.swipeLeftAction) {
                    Action.OpenApp -> openSwipeLeftApp()
                    else -> handleOtherAction(action)
                }
            }

            override fun onSwipeRight() {
                super.onSwipeRight()
                when(val action = prefs.swipeRightAction) {
                    Action.OpenApp -> openSwipeRightApp()
                    else -> handleOtherAction(action)
                }
            }

            override fun onSwipeUp() {
                super.onSwipeUp()
                when(val action = prefs.swipeUpAction) {
                    Action.OpenApp -> openSwipeUpApp()
                    else -> handleOtherAction(action)
                }
            }

            override fun onSwipeDown() {
                super.onSwipeDown()
                when(val action = prefs.swipeDownAction) {
                    Action.OpenApp -> openSwipeDownApp()
                    else -> handleOtherAction(action)
                }
            }

            override fun onLongClick() {
                super.onLongClick()
                try {
                    findNavController().navigate(R.id.action_mainFragment_to_settingsFragment)
                    // viewModel.firstOpen(false)
                } catch (e: java.lang.Exception) {
                }
            }

            override fun onDoubleClick() {
                super.onDoubleClick()
                when(val action = prefs.doubleTapAction) {
                    Action.OpenApp -> openDoubleTapApp()
                    else -> handleOtherAction(action)
                }
            }
        }
    }

    private fun getHomeAppsGestureListener(context: Context, view: View): View.OnTouchListener {
        return object : ViewSwipeTouchListener(context, view) {
            override fun onLongClick(view: View) {
                super.onLongClick(view)
                textOnLongClick(view)
            }

            override fun onClick(view: View) {
                super.onClick(view)
                textOnClick(view)
            }
            
            override fun onSwipeLeft() {
                super.onSwipeLeft()
                when(val action = prefs.swipeLeftAction) {
                    Action.OpenApp -> openSwipeLeftApp()
                    else -> handleOtherAction(action)
                }
            }

            override fun onSwipeRight() {
                super.onSwipeRight()
                when(val action = prefs.swipeRightAction) {
                    Action.OpenApp -> openSwipeRightApp()
                    else -> handleOtherAction(action)
                }
            }

            override fun onSwipeUp() {
                super.onSwipeUp()
                when(val action = prefs.swipeUpAction) {
                    Action.OpenApp -> openSwipeUpApp()
                    else -> handleOtherAction(action)
                }
            }

            override fun onSwipeDown() {
                super.onSwipeDown()
                when(val action = prefs.swipeDownAction) {
                    Action.OpenApp -> openSwipeDownApp()
                    else -> handleOtherAction(action)
                }
            }
        }
    }

    // Makes all home apps fit between the clock area and the bottom of the screen:
    // starts from the normal text size and shrinks text and spacing only as much as needed.
    private fun fitHomeApps() {
        val layout = _binding?.homeAppsLayout ?: return
        val available = layout.height - layout.paddingTop - layout.paddingBottom
        if (available <= 0 || layout.childCount == 0) return

        val baseSize = prefs.textSize.toFloat()
        val basePadding = resources.getDimensionPixelSize(R.dimen.home_app_padding_vertical)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(
            layout.width - layout.paddingLeft - layout.paddingRight, View.MeasureSpec.AT_MOST
        )
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)

        fun apply(size: Float, padding: Int): Int {
            var total = 0
            layout.children.forEach { child ->
                val text = child as TextView
                text.textSize = size
                text.setPadding(text.paddingLeft, padding, text.paddingRight, padding)
                text.measure(widthSpec, heightSpec)
                total += text.measuredHeight
            }
            return total
        }

        var size = baseSize
        var padding = basePadding
        var needed = apply(size, padding)
        // shrink step by step; 10sp is the smallest readable size
        while (needed > available && size > 10f) {
            val scale = (available.toFloat() / needed).coerceIn(0.5f, 0.95f)
            size = (size * scale).coerceAtLeast(10f)
            padding = (padding * scale).toInt()
            needed = apply(size, padding)
        }
    }

    // updates number of apps visible on home screen
    // does nothing if number has not changed
    private fun updateAppCount(newAppsNum: Int) {
        val oldAppsNum = binding.homeAppsLayout.size // current number
        val diff = oldAppsNum - newAppsNum

        if (diff in 1..oldAppsNum) { // 1 <= diff <= oldNumApps
            binding.homeAppsLayout.removeViews(newAppsNum, diff)
            binding.homeAppsLayout.post { fitHomeApps() }
        } else if (diff < 0) {
            val alignment = prefs.homeAlignment.value() // make only one call to prefs and store here

            // add all missing apps to list
            for (i in oldAppsNum until newAppsNum) {
                val view = layoutInflater.inflate(R.layout.home_app_button, null) as TextView
                view.apply {
                    textSize = prefs.textSize.toFloat()
                    id = i
                    text = prefs.getHomeAppModel(i).appLabel
                    setOnTouchListener(getHomeAppsGestureListener(context, this))
                    if (!prefs.extendHomeAppsArea) {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    gravity = alignment
                }
                binding.homeAppsLayout.addView(view)
            }
            binding.homeAppsLayout.post { fitHomeApps() }
        }
    }
}
