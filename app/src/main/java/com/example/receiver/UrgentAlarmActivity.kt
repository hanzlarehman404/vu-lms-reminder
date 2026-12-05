package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.repository.VuLmsRepository
import com.example.ui.screens.VuLmsWebViewActivity
import com.example.ui.theme.VuLmsTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UrgentAlarmActivity : ComponentActivity() {

    private var activityIdState by mutableStateOf("")
    private var titleState by mutableStateOf("Urgent Deadline Approaching!")
    private var courseCodeState by mutableStateOf("VU COURSE")
    private var endDateState by mutableLongStateOf(System.currentTimeMillis())
    private var urlState by mutableStateOf("")
    private var isFeeChallanState by mutableStateOf(false)
    private var challanNoState by mutableStateOf("")

    private val playbackStoppedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AlarmPlaybackService.ACTION_ALARM_PLAYBACK_STOPPED && !isFinishing) {
                finish()
            }
        }
    }
    private var isStopReceiverRegistered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Setup wake up & show when locked
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        applyIntentMetadataAndStartPlayback(intent)

        setContent {
            VuLmsTheme(darkTheme = true) {
                UrgentAlarmScreen(
                    title = titleState,
                    courseCode = courseCodeState,
                    endDate = endDateState,
                    isFeeChallan = isFeeChallanState,
                    onDismiss = {
                        AlarmPlaybackCoordinator.stopAlarm(this, reason = "user_dismissed")
                        finish()
                    },
                    onSnooze = { minutes ->
                        AlarmPlaybackCoordinator.stopAlarm(this, reason = "snoozed")
                        if (isFeeChallanState && challanNoState.isNotBlank()) {
                            AlarmScheduler(this).scheduleFeeSnooze(challanNoState, minutes)
                        } else {
                            AlarmScheduler(this).scheduleSnooze(activityIdState, minutes)
                        }
                        finish()
                    },
                    onOkAndResync = {
                        AlarmPlaybackCoordinator.stopAlarm(this, reason = "ok_and_resync")
                        CoroutineScope(Dispatchers.IO).launch {
                            val repo = VuLmsRepository(this@UrgentAlarmActivity)
                            val syncRes = repo.syncActivities()
                            val count = syncRes.getOrDefault(0)
                            NotificationHelper(this@UrgentAlarmActivity).showResyncConfirmationNotification(
                                activitiesCount = count,
                                message = "VU LMS synced! Completed activities verified automatically."
                            )
                        }
                        finish()
                    },
                    onOpenLms = {
                        AlarmPlaybackCoordinator.stopAlarm(this, reason = "open_lms")
                        try {
                            val targetUrl = urlState.ifBlank {
                                if (isFeeChallanState) {
                                    com.example.ui.screens.VuLmsWebViewSecurity.ACCOUNT_BOOK_URL
                                } else {
                                    com.example.ui.screens.VuLmsWebViewSecurity.DEFAULT_HOME_URL
                                }
                            }
                            startActivity(VuLmsWebViewActivity.createIntent(this, targetUrl))
                        } catch (_: Exception) {
                        }
                        finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Overlapping trigger: join/update the single active playback session cleanly.
        applyIntentMetadataAndStartPlayback(intent)
    }

    override fun onStart() {
        super.onStart()
        if (!isStopReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                playbackStoppedReceiver,
                IntentFilter(AlarmPlaybackService.ACTION_ALARM_PLAYBACK_STOPPED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isStopReceiverRegistered = true
        }
    }

    override fun onStop() {
        if (isStopReceiverRegistered) {
            try {
                unregisterReceiver(playbackStoppedReceiver)
            } catch (_: Exception) {
            }
            isStopReceiverRegistered = false
        }
        super.onStop()
    }

    override fun onDestroy() {
        if (isFinishing) {
            AlarmPlaybackCoordinator.stopAlarm(this, reason = "activity_finishing")
        }
        super.onDestroy()
    }

    private fun applyIntentMetadataAndStartPlayback(targetIntent: Intent) {
        val activityId = targetIntent.getStringExtra(EXTRA_ACTIVITY_ID).orEmpty()
        val isFeeChallan = targetIntent.getBooleanExtra(EXTRA_IS_FEE_CHALLAN, false)
        val challanNo = targetIntent.getStringExtra(EXTRA_CHALLAN_NO).orEmpty()
        val title = targetIntent.getStringExtra(EXTRA_ACTIVITY_TITLE).orEmpty()
            .ifEmpty { if (isFeeChallan) "Urgent Fee Challan Due Today!" else "Urgent Deadline Approaching!" }
        val courseCode = targetIntent.getStringExtra(EXTRA_COURSE_CODE).orEmpty()
            .ifEmpty { if (isFeeChallan) "FEE CHALLAN" else "VU COURSE" }
        val endDate = targetIntent.getLongExtra(EXTRA_END_DATE, System.currentTimeMillis())
        val url = targetIntent.getStringExtra(EXTRA_URL).orEmpty()

        activityIdState = activityId
        titleState = title
        courseCodeState = courseCode
        endDateState = endDate
        urlState = url
        isFeeChallanState = isFeeChallan
        challanNoState = challanNo

        AlarmPlaybackCoordinator.startOrUpdateAlarm(
            context = this,
            metadata = AlarmPlaybackMetadata(
                activityId = activityId,
                title = title,
                courseCode = courseCode,
                endDate = endDate,
                url = url,
                isFeeChallan = isFeeChallan,
                challanNo = challanNo
            )
        )
    }

    companion object {
        const val EXTRA_ACTIVITY_ID = "extra_activity_id"
        const val EXTRA_ACTIVITY_TITLE = "extra_activity_title"
        const val EXTRA_COURSE_CODE = "extra_course_code"
        const val EXTRA_END_DATE = "extra_end_date"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_IS_FEE_CHALLAN = "extra_is_fee_challan"
        const val EXTRA_CHALLAN_NO = "extra_challan_no"
    }
}

@Composable
fun UrgentAlarmScreen(
    title: String,
    courseCode: String,
    endDate: Long,
    isFeeChallan: Boolean = false,
    onDismiss: () -> Unit,
    onSnooze: (Int) -> Unit,
    onOkAndResync: () -> Unit,
    onOpenLms: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )

    val remainingMillis = (endDate - System.currentTimeMillis()).coerceAtLeast(0)
    val hoursLeft = remainingMillis / (3600 * 1000)
    val minutesLeft = (remainingMillis % (3600 * 1000)) / (60 * 1000)

    val formattedDeadline = remember(endDate) {
        val sdf = SimpleDateFormat("EEEE, dd MMM yyyy 'at' hh:mm a", Locale.getDefault())
        sdf.format(Date(endDate))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF2E0909),
                        Color(0xFF140303),
                        Color(0xFF070101)
                    )
                )
            )
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            // Header Section
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFFFF3B30).copy(alpha = 0.2f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF3B30))
                ) {
                    Text(
                        text = if (isFeeChallan) "🚨 FEE DUE TODAY 🚨" else "🚨 DEADLINE TODAY 🚨",
                        color = Color(0xFFFF453A),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }

                Spacer(modifier = Modifier.height(28.dp))

                Box(
                    modifier = Modifier
                        .size(110.dp)
                        .scale(pulseScale)
                        .background(Color(0xFFFF3B30).copy(alpha = 0.15f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .background(Color(0xFFFF3B30), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Alarm,
                            contentDescription = "Urgent Alarm",
                            tint = Color.White,
                            modifier = Modifier.size(44.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF1F2937)
                ) {
                    Text(
                        text = courseCode,
                        color = Color(0xFF60A5FA),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = title,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 28.sp
                )

                Spacer(modifier = Modifier.height(16.dp))

                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF241414))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (hoursLeft > 0) "$hoursLeft hrs $minutesLeft mins remaining" else "$minutesLeft mins remaining!",
                            color = Color(0xFFFF6961),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Due: $formattedDeadline",
                            color = Color(0xFFA1A1AA),
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // Actions Section
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onOkAndResync,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00A65A)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("OK & Resync Now", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }

                OutlinedButton(
                    onClick = onOpenLms,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF60A5FA))
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isFeeChallan) "Open Account Book" else "Open VU LMS",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onSnooze(15) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("alarm_snooze_15_button"),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        border = BorderStroke(1.dp, Color(0xFF60A5FA).copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF93C5FD))
                    ) {
                        Icon(Icons.Default.Snooze, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Snooze 15m", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }

                    OutlinedButton(
                        onClick = { onSnooze(30) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("alarm_snooze_30_button"),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        border = BorderStroke(1.dp, Color(0xFF60A5FA).copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF93C5FD))
                    ) {
                        Icon(Icons.Default.Snooze, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Snooze 30m", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }

                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .widthIn(min = 200.dp)
                        .heightIn(min = 48.dp)
                        .testTag("alarm_dismiss_button"),
                    shape = RoundedCornerShape(24.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.White.copy(alpha = 0.08f),
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Dismiss", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
