package com.kunjika.app

import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.kunjika.app.data.local.AppDatabase
import com.kunjika.app.data.preferences.UserPreferences
import com.kunjika.app.data.repository.HistoryRepository
import com.kunjika.app.data.repository.PasswordRepository
import com.kunjika.app.ui.MainNavigation
import com.kunjika.app.ui.NavigationTab
import com.kunjika.app.ui.theme.KunjikaTheme
import com.kunjika.app.ui.viewmodel.AuthViewModel
import com.kunjika.app.ui.viewmodel.GeneratorViewModel
import com.kunjika.app.ui.viewmodel.SettingsViewModel
import com.kunjika.app.ui.viewmodel.VaultViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {

    private lateinit var authViewModel: AuthViewModel
    private lateinit var generatorViewModel: GeneratorViewModel
    private lateinit var vaultViewModel: VaultViewModel
    private lateinit var settingsViewModel: SettingsViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.decorView.filterTouchesWhenObscured = true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            window.decorView.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
        }

        // Database is NEVER opened prior to Master authentication.
        val userPreferences = UserPreferences(applicationContext)

        vaultViewModel = ViewModelProvider(this, makeViewModelFactory {
            VaultViewModel(initialRepository = null)
        })[VaultViewModel::class.java]

        generatorViewModel = ViewModelProvider(this, makeViewModelFactory {
            GeneratorViewModel(initialRepository = HistoryRepository(null))
        })[GeneratorViewModel::class.java]

        settingsViewModel = ViewModelProvider(this, makeViewModelFactory {
            SettingsViewModel(
                userPreferences = userPreferences,
                exportItemsProvider = { vaultViewModel.getExportablePasswords() }
            )
        })[SettingsViewModel::class.java]

        authViewModel = ViewModelProvider(this, makeViewModelFactory {
            AuthViewModel(
                userPreferences = userPreferences,
                onMasterUnlocked = {
                    withContext(Dispatchers.IO) {
                        val database = AppDatabase.getUnlockedDatabase(applicationContext)
                        val repository = PasswordRepository(database.passwordDao(), database.blockDao())
                        val historyRepository = HistoryRepository(database.historyDao())
                        vaultViewModel.attachMasterRepository(repository)
                        settingsViewModel.attachRepository(repository)
                        generatorViewModel.attachHistoryRepository(historyRepository)
                        if (database.blockDao().getLatestBlock() == null) {
                            runCatching { repository.recordPinCreateBlock() }
                        }
                    }
                },
                onDecoyUnlocked = {
                    vaultViewModel.enableDecoyVault(true)
                    settingsViewModel.attachRepository(null)
                    generatorViewModel.attachHistoryRepository(HistoryRepository(null))
                },
                onSessionLocked = {
                    vaultViewModel.onSessionLocked()
                    settingsViewModel.attachRepository(null)
                    generatorViewModel.attachHistoryRepository(HistoryRepository(null))
                }
            )
        })[AuthViewModel::class.java]

        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                authViewModel.onAppBackgrounded()
            }

            override fun onStart(owner: LifecycleOwner) {
                authViewModel.onAppForegrounded()
            }
        })

        val initialTab = when (intent?.data?.host) {
            "generator" -> NavigationTab.GENERATOR
            "vault" -> NavigationTab.VAULT
            else -> NavigationTab.GENERATOR
        }

        setContent {
            val useDynamicColor by settingsViewModel.useDynamicColor.collectAsState()
            val useDarkTheme by settingsViewModel.useDarkTheme.collectAsState()
            KunjikaTheme(darkTheme = useDarkTheme, dynamicColor = useDynamicColor) {
                MainNavigation(
                    authViewModel = authViewModel,
                    generatorViewModel = generatorViewModel,
                    vaultViewModel = vaultViewModel,
                    settingsViewModel = settingsViewModel,
                    initialTab = initialTab
                )
            }
        }
    }

    private fun <T : ViewModel> makeViewModelFactory(createViewModel: () -> T) =
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = createViewModel() as VM
        }
}
