package com.protecme.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Thin HTTP client for the ProtecMe .NET Azure Functions backend
 * (women safety/backend). Uses HttpURLConnection so no extra Gradle deps are needed.
 *
 * Routes (host.json routePrefix = "api"):
 *   POST  /api/users/register
 *   POST  /api/sos/trigger
 *   POST  /api/location/ping
 *   POST  /api/sos/cancel
 *   POST  /api/notes/append
 *   POST  /api/evidence/upload   (multipart/form-data -> MongoDB GridFS)
 *   GET   /api/incidents
 *   GET   /api/health
 *
 * The base URL is resolved lazily so the user can change the server address at runtime.
 * Default 10.0.2.2 is the Android emulator's alias for the host machine's localhost.
 */
class ProtecMeApi(private val baseUrlProvider: () -> String) {

    data class Result(val ok: Boolean, val code: Int, val body: String)

    suspend fun health(): Result = request("GET", "health", null)

    suspend fun registerUser(body: JSONObject): Result = request("POST", "users/register", body.toString())

    suspend fun triggerSos(body: JSONObject): Result = request("POST", "sos/trigger", body.toString())

    suspend fun locationPing(body: JSONObject): Result = request("POST", "location/ping", body.toString())

    suspend fun cancelSos(body: JSONObject): Result = request("POST", "sos/cancel", body.toString())

    suspend fun appendNote(body: JSONObject): Result = request("POST", "notes/append", body.toString())

    /**
     * Uploads a recorded audio evidence file to the backend as multipart/form-data.
     * Matches EvidenceMediaFunction.UploadEvidence (POST /api/evidence/upload) which
     * reads the first file part plus the `incidentId` and `userId` text fields and
     * stores the bytes in MongoDB GridFS.
     */
    suspend fun uploadEvidence(
        incidentId: String,
        userId: String,
        file: File,
        contentType: String = "audio/mp4"
    ): Result = withContext(Dispatchers.IO) {
        val base = baseUrlProvider().trim().trimEnd('/')
        val boundary = "----ProtecMeBoundary${System.currentTimeMillis()}"
        val conn = (URL("$base/evidence/upload").openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 5000
            conn.readTimeout = 20000          // uploads can take longer than JSON calls
            conn.doOutput = true
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")

            DataOutputStream(conn.outputStream).use { out ->
                writeFormField(out, boundary, "incidentId", incidentId)
                writeFormField(out, boundary, "userId", userId)
                // File part
                out.writeBytes("--$boundary\r\n")
                out.writeBytes(
                    "Content-Disposition: form-data; name=\"file\"; filename=\"${file.name}\"\r\n"
                )
                out.writeBytes("Content-Type: $contentType\r\n\r\n")
                file.inputStream().use { it.copyTo(out, 16 * 1024) }
                out.writeBytes("\r\n")
                out.writeBytes("--$boundary--\r\n")
                out.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            Result(code in 200..299, code, text)
        } catch (e: Exception) {
            Result(false, -1, e.message ?: "upload error")
        } finally {
            conn.disconnect()
        }
    }

    private fun writeFormField(out: DataOutputStream, boundary: String, name: String, value: String) {
        out.writeBytes("--$boundary\r\n")
        out.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
        out.write(value.toByteArray(Charsets.UTF_8))
        out.writeBytes("\r\n")
    }

    private suspend fun request(method: String, path: String, body: String?): Result =
        withContext(Dispatchers.IO) {
            val base = baseUrlProvider().trim().trimEnd('/')
            val conn = (URL("$base/$path").openConnection() as HttpURLConnection)
            try {
                conn.requestMethod = method
                conn.connectTimeout = 5000
                conn.readTimeout = 8000
                conn.setRequestProperty("Accept", "application/json")
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                Result(code in 200..299, code, text)
            } catch (e: Exception) {
                Result(false, -1, e.message ?: "network error")
            } finally {
                conn.disconnect()
            }
        }
}
