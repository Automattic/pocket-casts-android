package au.com.shiftyjelly.pocketcasts.debug

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import au.com.shiftyjelly.pocketcasts.models.db.AppDatabase
import au.com.shiftyjelly.pocketcasts.preferences.di.PrivateSharedPreferences
import au.com.shiftyjelly.pocketcasts.preferences.di.PublicSharedPreferences
import au.com.shiftyjelly.pocketcasts.servers.di.LustroNetworkInterceptor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.twinsen81.lustro.Lustro
import io.github.twinsen81.lustro.logs.LogsDebugTab
import io.github.twinsen81.lustro.network.NetworkDebugTab
import io.github.twinsen81.lustro.prefs.PrefsDebugTab
import io.github.twinsen81.lustro.prefs.PrefsFile
import io.github.twinsen81.lustro.screen.ScreenDebugTab
import io.github.twinsen81.lustro.sqlite.SqliteDb
import io.github.twinsen81.lustro.sqlite.SqliteDebugTab
import io.github.twinsen81.lustro.work.WorkDebugTab
import javax.inject.Singleton
import okhttp3.Interceptor

@Module
@InstallIn(SingletonComponent::class)
object LustroModule {
    @Provides
    @Singleton
    fun provideLustro(
        @ApplicationContext context: Context,
        @PublicSharedPreferences publicPreferences: SharedPreferences,
        @PrivateSharedPreferences privatePreferences: SharedPreferences,
        database: AppDatabase,
        workTab: WorkDebugTab,
    ): Lustro = Lustro.builder(context as Application)
        .addTab(NetworkDebugTab.create())
        .addTab(LogsDebugTab.create())
        .addTab(
            PrefsDebugTab.create(
                context = context,
                files = listOf(
                    PrefsFile("${context.packageName}_preferences", publicPreferences),
                    PrefsFile("POCKETCASTS_SECURE", privatePreferences),
                ),
            ),
        )
        .addTab(
            SqliteDebugTab.create(
                listOf(
                    SqliteDb.support(
                        name = "pocketcasts",
                        writable = true,
                    ) { database.openHelper.writableDatabase },
                ),
                discoverFrom = context,
            ),
        )
        .addTab(workTab)
        .addTab(ScreenDebugTab.create(context))
        .build()

    @Provides
    @Singleton
    fun provideLustroWorkTab(@ApplicationContext context: Context): WorkDebugTab = WorkDebugTab.create(context)

    @Provides
    @LustroNetworkInterceptor
    fun provideLustroNetworkInterceptor(lustro: Lustro): Interceptor = lustro.networkInterceptor()
}
