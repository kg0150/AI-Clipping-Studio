
package com.example.aiclippingstudio

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException

data class ClipItem(
    val name: String,
    val url: String,
    val start: Double,
    val duration: Double
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                ClipperScreen()
            }
        }
    }
}

@Composable
fun ClipperScreen() {
    val context = LocalContext.current
    val mainHandler = Handler(Looper.getMainLooper())

    var selectedName by remember {
        mutableStateOf("No video selected")
    }

    var selectedUri by remember {
        mutableStateOf<Uri?>(null)
    }

    var status by remember {
        mutableStateOf("Choose a video to begin.")
    }

    var busy by remember {
        mutableStateOf(false)
    }

    var clips by remember {
        mutableStateOf(listOf<ClipItem>())
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedUri = uri
            selectedName = uri.lastPathSegment ?: "Selected video"
            status = "Video selected. Ready to create clips."
            clips = emptyList()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {

        Text(
            "AI Clipping Studio",
            style = MaterialTheme.typography.headlineMedium
        )

        Text("Create automatic 30-second vertical clips.")

        OutlinedButton(
            onClick = {
                picker.launch(arrayOf("video/*"))
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Choose Video")
        }

        Text(selectedName)

        Button(
            enabled = selectedUri != null && !busy,
            onClick = {
                val uri = selectedUri ?: return@Button

                busy = true
                status = "Uploading and processing video..."

                Thread {
                    try {
                        val input =
                            context.contentResolver.openInputStream(uri)
                                ?: throw IOException("Cannot open video")

                        val bytes = input.use { stream ->
                            val output = ByteArrayOutputStream()
                            val buffer = ByteArray(1024 * 1024)

                            while (true) {
                                val n = stream.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n)
                            }

                            output.toByteArray()
                        }

                        val body = MultipartBody.Builder()
                            .setType(MultipartBody.FORM)
                            .addFormDataPart(
                                "video",
                                "stream.mp4",
                                bytes.toRequestBody(
                                    "video/mp4".toMediaType()
                                )
                            )
                            .build()

                        val request = Request.Builder()
                            .url(BuildConfig.BASE_URL + "api/clip")
                            .post(body)
                            .build()

                        OkHttpClient().newCall(request)
                            .execute().use { response ->

                                if (!response.isSuccessful) {
                                    throw IOException(
                                        "Server error: ${response.code}"
                                    )
                                }

                                val json = JSONObject(
                                    response.body?.string() ?: "{}"
                                )

                                val array = json.getJSONArray("clips")
                                val result = mutableListOf<ClipItem>()

                                for (i in 0 until array.length()) {
                                    val item = array.getJSONObject(i)

                                    result.add(
                                        ClipItem(
                                            item.getString("name"),
                                            BuildConfig.BASE_URL +
                                                item.getString("url")
                                                    .removePrefix("/"),
                                            item.getDouble("start_seconds"),
                                            item.getDouble("duration_seconds")
                                        )
                                    )
                                }

                                mainHandler.post {
                                    clips = result
                                    status =
                                        "Finished: ${result.size} clips created."
                                    busy = false
                                }
                            }

                    } catch (e: Exception) {
                        mainHandler.post {
                            status = "Error: ${e.message}"
                            busy = false
                        }
                    }
                }.start()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (busy) "Processing..."
                else "Create 30 Second Clips"
            )
        }

        if (busy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth()
            )
        }

        Text(status)

        if (clips.isNotEmpty()) {
            Text(
                "Your Clips",
                style = MaterialTheme.typography.titleLarge
            )

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(clips) { clip ->
                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Text(clip.name)
                            Text("Start: ${clip.start} seconds")
                            Text("Duration: ${clip.duration} seconds")
                            Text(clip.url)
                        }
                    }
                }
            }
        }

        Text(
            "Use only videos you own or have permission to edit.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}
