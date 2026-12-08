package app.voicespace.core

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.serializer.KotlinXSerializer
import io.github.jan.supabase.storage.Storage
import kotlinx.serialization.json.Json
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SupabaseModule {

    @Provides
    @Singleton
    fun provideSupabase(): SupabaseClient = createSupabaseClient(
        // A placeholder keeps the app launchable without secrets; it then shows a setup screen.
        supabaseUrl = if (AppConfig.isSupabaseConfigured) AppConfig.supabaseUrl else "https://not-configured.invalid",
        supabaseKey = AppConfig.supabaseKey.ifBlank { "not-configured" },
    ) {
        defaultSerializer = KotlinXSerializer(Json { ignoreUnknownKeys = true; explicitNulls = false })
        install(Auth) {
            scheme = AppConfig.DEEPLINK_SCHEME
            host = AppConfig.DEEPLINK_HOST
        }
        install(Postgrest)
        install(Storage)
        install(Functions)
        install(io.github.jan.supabase.realtime.Realtime)
    }
}
