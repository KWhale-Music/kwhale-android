package org.dueattendant149.kwhale.widget

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.dueattendant149.kwhale.player.PlaybackService

private const val CONNECT_TIMEOUT_MS = 5_000L
private const val COMMAND_TIMEOUT_MS = 4_000L

/**
 * Sends widget transport commands through a short-lived MediaController using
 * custom SessionCommands handled synchronously by PlaybackService on its main thread.
 *
 * Everything runs to completion before [ActionCallback.onAction] returns:
 *  - controller creation and all controller calls happen on the main thread;
 *  - sendCustomCommand's ListenableFuture is awaited without blocking the main thread;
 *  - releaseFuture is called afterwards inside NonCancellable so the binding is never leaked.
 */
internal object WidgetCommandRunner {

    suspend fun sendTransportCommand(
        context: Context,
        glanceId: GlanceId,
        customAction: String,
    ): Boolean {
        val appContext = context.applicationContext
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future: ListenableFuture<MediaController> = withContext(Dispatchers.Main.immediate) {
            MediaController.Builder(appContext, token).buildAsync()
        }

        try {
            val controller = awaitFuture(appContext, future, CONNECT_TIMEOUT_MS)
            if (controller == null) {
                Log.e(WIDGET_TAG, "Timed out connecting MediaController for $customAction")
                WidgetStatePublisher.publishError(appContext, "Не удалось подключиться к плееру")
                return false
            }

            val result: SessionResult? = withContext(Dispatchers.Main.immediate) {
                val commandFuture = controller.sendCustomCommand(
                    SessionCommand(customAction, Bundle.EMPTY),
                    Bundle.EMPTY,
                )
                awaitFuture(appContext, commandFuture, COMMAND_TIMEOUT_MS)
            }

            when {
                result == null -> {
                    Log.e(WIDGET_TAG, "Custom command timed out: $customAction")
                    WidgetStatePublisher.publishError(appContext, "Плеер не ответил вовремя")
                    return false
                }
                result.resultCode == SessionResult.RESULT_SUCCESS ||
                    result.resultCode == SessionResult.RESULT_INFO_SKIPPED -> {
                    // PlaybackService already pushed the new ExoPlayer state; refresh this widget too.
                    PlayerWidget().update(appContext, glanceId)
                    return true
                }
                result.resultCode == SessionResult.RESULT_ERROR_INVALID_STATE -> {
                    // Queue is empty and nothing restorable — render a clean Empty card, not an error.
                    Log.i(WIDGET_TAG, "Custom command on empty queue: $customAction")
                    WidgetStatePublisher.refreshFromController(appContext, controller)
                    PlayerWidget().update(appContext, glanceId)
                    return true
                }
                result.resultCode == SessionResult.RESULT_ERROR_NOT_SUPPORTED -> {
                    Log.w(WIDGET_TAG, "Custom command unsupported, using standard player calls: $customAction")
                    runStandardFallback(controller, customAction)
                    WidgetStatePublisher.refreshFromController(appContext, controller)
                    return true
                }
                else -> {
                    Log.e(WIDGET_TAG, "Custom command failed: $customAction code=${result.resultCode}")
                    WidgetStatePublisher.publishError(appContext, errorTextForCode(result.resultCode))
                    return false
                }
            }
        } catch (ce: CancellationException) {
            Log.w(WIDGET_TAG, "Widget command cancelled: $customAction")
            throw ce
        } catch (t: Throwable) {
            Log.e(WIDGET_TAG, "Widget command failed with exception: $customAction", t)
            try {
                WidgetStatePublisher.publishError(appContext, t.message ?: "Ошибка выполнения команды")
            } catch (publishCe: CancellationException) {
                throw publishCe
            } catch (publishError: Throwable) {
                Log.e(WIDGET_TAG, "Failed to persist widget error state", publishError)
            }
            return false
        } finally {
            releaseControllerFuture(future)
        }
    }

    private suspend fun runStandardFallback(controller: MediaController, customAction: String) {
        withContext(Dispatchers.Main.immediate) {
            when (customAction) {
                PlaybackService.ACTION_WIDGET_PLAY_PAUSE -> {
                    if (controller.isPlaying) {
                        controller.pause()
                    } else {
                        if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
                        controller.play()
                    }
                }
                PlaybackService.ACTION_WIDGET_NEXT -> {
                    if (controller.hasNextMediaItem()) controller.seekToNextMediaItem() else controller.seekToDefaultPosition(0)
                }
                PlaybackService.ACTION_WIDGET_PREVIOUS -> {
                    if (controller.hasPreviousMediaItem()) controller.seekToPreviousMediaItem() else controller.seekTo(0L)
                }
            }
        }
    }

    private fun errorTextForCode(code: Int): String = when (code) {
        SessionResult.RESULT_ERROR_PERMISSION_DENIED -> "Нет разрешения на управление плеером"
        SessionResult.RESULT_ERROR_IO -> "Ошибка ввода-вывода плеера"
        SessionResult.RESULT_ERROR_SESSION_DISCONNECTED -> "Сессия плеера отключена"
        else -> "Плеер отклонил команду (код $code)"
    }
}

class TogglePlaybackAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        WidgetCommandRunner.sendTransportCommand(context, glanceId, PlaybackService.ACTION_WIDGET_PLAY_PAUSE)
    }
}

class NextTrackAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        WidgetCommandRunner.sendTransportCommand(context, glanceId, PlaybackService.ACTION_WIDGET_NEXT)
    }
}

class PreviousTrackAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        WidgetCommandRunner.sendTransportCommand(context, glanceId, PlaybackService.ACTION_WIDGET_PREVIOUS)
    }
}

class RetryWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appContext = context.applicationContext
        Log.i(WIDGET_TAG, "Retry requested for glanceId=$glanceId")
        WidgetStatePublisher.refreshFromMediaController(
            appContext,
            connectTimeoutMs = 5_000L,
            showErrorOnFailure = true,
        )
        try {
            PlayerWidget().update(appContext, glanceId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(WIDGET_TAG, "Widget update after retry failed", t)
        }
    }
}
