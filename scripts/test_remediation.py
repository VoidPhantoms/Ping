"""Source-wiring regression checks for the five approved Ping remediations.

These checks complement executable Kotlin/Node tests; they are not device/runtime tests.
"""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]


def source(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


class ApprovedRemediationWiringTests(unittest.TestCase):
    def test_b01_text_reuses_same_nonce_and_read_marker_is_outside_send_catch(self):
        chat = source("app/src/main/java/com/voidphantoms/ping/ui/ChatScreen.kt")
        backend = source("app/src/main/java/com/voidphantoms/ping/data/PingBackend.kt")
        store = source("app/src/main/java/com/voidphantoms/ping/data/PingOfflineStore.kt")
        self.assertIn("val clientNonce = if (editTarget == null) UUID.randomUUID().toString() else null", chat)
        self.assertIn("clientNonce = clientNonce!!", chat)
        self.assertIn("replyToId = replyTarget?.id, clientNonce = clientNonce!!", chat)
        self.assertIn("clientNonce: String = UUID.randomUUID().toString()", store)
        self.assertIn("backend.markRead(conversation.conversationId) } }", chat)
        self.assertIn("fun uploadImageAndSend(", backend)
        self.assertIn(""""image", clientNonce""", backend)

    def test_b01_all_media_upload_paths_reuse_the_offline_nonce(self):
        chat = source("app/src/main/java/com/voidphantoms/ping/ui/ChatScreen.kt")
        self.assertGreaterEqual(chat.count("UUID.randomUUID().toString()"), 4)
        self.assertGreaterEqual(chat.count("pending.third, type, clientNonce"), 1)
        self.assertGreaterEqual(chat.count('"audio", clientNonce'), 1)
        self.assertGreaterEqual(chat.count('"image", clientNonce'), 1)
        self.assertIn("payload.third, type, clientNonce", chat)

    def test_b01_mark_read_failure_cannot_enqueue_confirmed_image_send(self):
        chat = source("app/src/main/java/com/voidphantoms/ping/ui/ChatScreen.kt")
        image_flow = chat[chat.index("val imagePicker"):chat.index("val filePicker")]
        self.assertLess(image_flow.index("serverSendCompleted = true"), image_flow.index("catch (e: Exception)"))
        self.assertLess(image_flow.index("finally { sending = false }"), image_flow.index("backend.markRead"))

    def test_b03_push_function_retries_and_surfaces_provider_failures(self):
        push = source("supabase/functions/ping-push/index.ts")
        helper = source("supabase/functions/ping-push/fcm_delivery.ts")
        self.assertIn("FCM_MAX_ATTEMPTS = 3", push)
        self.assertIn("sendFcmWithRetry", push)
        self.assertIn("isRetryableFcmStatus(response.status)", push)
        self.assertIn("{ status: 502 }", push)
        self.assertIn("{ status: 422 }", push)
        self.assertIn("isUnregisteredFcmToken", push)
        self.assertIn("status >= 500", helper)

    def test_b06_status_storage_object_is_deleted_before_the_status_row(self):
        backend = source("app/src/main/java/com/voidphantoms/ping/data/PingBackend.kt")
        delete_body = backend[backend.index("fun deleteStatus(statusId: String)"):backend.index("fun signedImageUrl")]
        self.assertLess(delete_body.index("/storage/v1/object/ping-media/"), delete_body.index("/rest/v1/ping_statuses?id=eq."))
        self.assertIn("encodeOwnStatusMediaPath", delete_body)
        self.assertIn("segments[1] == userId", source("app/src/main/java/com/voidphantoms/ping/data/StatusMediaPath.kt"))

    def test_b07_outbox_is_per_item_and_failed_items_are_kept_and_retryable(self):
        worker = source("app/src/main/java/com/voidphantoms/ping/data/PingMessageSyncWorker.kt")
        store = source("app/src/main/java/com/voidphantoms/ping/data/PingOfflineStore.kt")
        policy = source("app/src/main/java/com/voidphantoms/ping/data/OutboxRetryPolicy.kt")
        self.assertIn("pendingForSync(session.userId)", worker)
        self.assertIn("catch (error: Exception)", worker)
        self.assertIn("recordTextFailure", worker)
        self.assertIn("recordActionFailure", worker)
        self.assertIn("sync_failed INTEGER NOT NULL DEFAULT 0", store)
        self.assertIn("retryFailedText", store)
        self.assertIn("retryFailedAction", store)
        self.assertIn("MAX_ATTEMPTS = 5", policy)
        self.assertIn("store.remove(pending.nonce)", worker)

    def test_b07_failed_outbox_items_are_visible_and_manually_retryable(self):
        chat = source("app/src/main/java/com/voidphantoms/ping/ui/ChatScreen.kt")
        store = source("app/src/main/java/com/voidphantoms/ping/data/PingOfflineStore.kt")
        self.assertIn("if (message.isFailed) onRetry()", chat)
        self.assertIn("store.retryFailedText(nonce)", chat)
        self.assertIn("store.retryFailedAction(nonce)", chat)
        self.assertIn("Not sent · kept on this device", chat)
        self.assertIn("fun retryFailedText(nonce: String): Boolean", store)
        self.assertIn("fun retryFailedAction(nonce: String): Boolean", store)

    def test_b08_polling_and_realtime_are_lifecycle_bound(self):
        shell = source("app/src/main/java/com/voidphantoms/ping/ui/PingScreens.kt")
        chat = source("app/src/main/java/com/voidphantoms/ping/ui/ChatScreen.kt")
        self.assertIn("repeatOnLifecycle(Lifecycle.State.RESUMED)", shell)
        self.assertGreaterEqual(chat.count("repeatOnLifecycle(Lifecycle.State.RESUMED)"), 3)
        self.assertIn("realtime?.close()", chat)
        self.assertIn('delay(12_000)', shell)
        self.assertIn('delay(4_000)', chat)


if __name__ == "__main__":
    unittest.main(verbosity=2)
