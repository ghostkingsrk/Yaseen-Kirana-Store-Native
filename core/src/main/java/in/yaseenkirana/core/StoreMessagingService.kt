package `in`.yaseenkirana.core
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
class StoreMessagingService:FirebaseMessagingService() {
 override fun onNewToken(token:String) { super.onNewToken(token)
  // FCM token will be registered with the existing Supabase Edge Function after identity is available.
 }
 override fun onMessageReceived(message:RemoteMessage) { super.onMessageReceived(message)
  // Native notification presentation and order deep-link routing are added with the identity/session flow.
 }
}
