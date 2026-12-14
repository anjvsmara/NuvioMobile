package com.nuvio.app.features.profiles

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.ServerConfiguration
import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.core.network.SupabaseProvider
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus

/** A process-local selection, not a saved profile index or a reusable PIN receipt. */
internal class ProfileEntryTarget private constructor(
    val profile: NuvioProfile,
    private val snapshot: ProfileState,
    private val auth: AuthState,
    private val backend: ServerConfiguration,
    private val client: SupabaseClient?,
    private val session: SessionStatus?,
) {
    val hasAuthenticatedSession: Boolean
        get() = session is SessionStatus.Authenticated

    fun isCurrent(): Boolean =
        ProfileRepository.state.value === snapshot &&
            AuthRepository.state.value === auth &&
            ServerConfigurationRepository.active.value === backend &&
            (client == null || (SupabaseProvider.client === client && client.auth.sessionStatus.value === session))

    companion object {
        fun capture(profile: NuvioProfile): ProfileEntryTarget? {
            val snapshot = ProfileRepository.state.value
            if (snapshot.profiles.singleOrNull { it.profileIndex == profile.profileIndex } != profile) return null
            val auth = AuthRepository.state.value
            val backend = ServerConfigurationRepository.active.value
            if (profile.pinEnabled && auth is AuthState.Authenticated &&
                (auth.isAnonymous || auth.userId != profile.userId)
            ) return null
            val client = if (profile.pinEnabled && auth is AuthState.Authenticated) SupabaseProvider.client else null
            val session = client?.auth?.sessionStatus?.value
            if (session is SessionStatus.Authenticated && session.session.user?.id != profile.userId) return null
            return ProfileEntryTarget(profile, snapshot, auth, backend, client, session).takeIf { it.isCurrent() }
        }
    }
}
