package com.example.watchme.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.example.watchme.model.UserProfile
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Manages user profile metadata and optional profile photos in Firebase
 * (Firebase Auth profile + Cloud Firestore `users/{uid}` + Firebase Storage `users/{uid}/profile.jpg`).
 */
class ProfileRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val storage: FirebaseStorage = FirebaseStorage.getInstance()
) {
    private fun userDoc(uid: String) = firestore.collection("users").document(uid)
    private fun photoRef(uid: String) = storage.reference.child("users/$uid/profile.jpg")

    suspend fun saveInitialProfile(
        context: Context?,
        email: String,
        displayName: String = "",
        photoUri: Uri? = null
    ): Result<UserProfile> = withContext(Dispatchers.IO) {
        val user = auth.currentUser
            ?: return@withContext Result.failure(IllegalStateException("User not authenticated"))

        val cleanName = displayName.trim().ifBlank {
            email.substringBefore("@").replaceFirstChar { it.uppercase() }
        }

        val uploadedPhotoUrl = if (photoUri != null && context != null) {
            uploadOrEncodePhoto(context, user.uid, photoUri)
        } else {
            null
        }

        // Update Firebase Auth profile metadata
        runCatching {
            val builder = UserProfileChangeRequest.Builder().setDisplayName(cleanName)
            if (!uploadedPhotoUrl.isNullOrBlank() && uploadedPhotoUrl.startsWith("http")) {
                builder.setPhotoUri(Uri.parse(uploadedPhotoUrl))
            }
            user.updateProfile(builder.build()).await()
        }.onFailure {
            Log.w(TAG, "FirebaseAuth updateProfile failed", it)
        }

        val now = System.currentTimeMillis()
        val profile = UserProfile(
            uid = user.uid,
            email = email.trim(),
            displayName = cleanName,
            photoUrl = uploadedPhotoUrl,
            createdAt = now,
            updatedAt = now
        )

        return@withContext try {
            userDoc(user.uid).set(
                mapOf(
                    "uid" to profile.uid,
                    "email" to profile.email,
                    "displayName" to profile.displayName,
                    "photoUrl" to profile.photoUrl,
                    "createdAt" to profile.createdAt,
                    "updatedAt" to profile.updatedAt
                ),
                SetOptions.merge()
            ).await()
            Result.success(profile)
        } catch (e: Exception) {
            Log.w(TAG, "Could not save initial profile to Firestore", e)
            Result.failure(e)
        }
    }

    suspend fun loadCurrentUserProfile(): Result<UserProfile> = withContext(Dispatchers.IO) {
        val user = auth.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Not logged in"))

        val authEmail = user.email.orEmpty()
        val authName = user.displayName.orEmpty()
        val authPhoto = user.photoUrl?.toString()?.takeIf { it.isNotBlank() }

        return@withContext try {
            val doc = userDoc(user.uid).get().await()
            if (doc.exists()) {
                val profile = UserProfile(
                    uid = user.uid,
                    email = doc.getString("email")?.takeIf { it.isNotBlank() } ?: authEmail,
                    displayName = doc.getString("displayName")?.takeIf { it.isNotBlank() }
                        ?: authName.ifBlank { authEmail.substringBefore("@") },
                    photoUrl = doc.getString("photoUrl")?.takeIf { it.isNotBlank() } ?: authPhoto,
                    createdAt = doc.getLong("createdAt") ?: System.currentTimeMillis(),
                    updatedAt = doc.getLong("updatedAt") ?: System.currentTimeMillis()
                )
                Result.success(profile)
            } else {
                // First time loading an older account without a Firestore profile doc
                val fallback = UserProfile(
                    uid = user.uid,
                    email = authEmail,
                    displayName = authName.ifBlank { authEmail.substringBefore("@") },
                    photoUrl = authPhoto
                )
                Result.success(fallback)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not load Firestore profile, using Auth fallback", e)
            Result.success(
                UserProfile(
                    uid = user.uid,
                    email = authEmail,
                    displayName = authName.ifBlank { authEmail.substringBefore("@") },
                    photoUrl = authPhoto
                )
            )
        }
    }

    suspend fun updateProfile(
        context: Context,
        displayName: String,
        newPhotoUri: Uri?,
        removePhoto: Boolean
    ): Result<UserProfile> = withContext(Dispatchers.IO) {
        val user = auth.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Not logged in"))

        val current = loadCurrentUserProfile().getOrNull()
        val cleanName = displayName.trim().ifBlank {
            user.email.orEmpty().substringBefore("@")
        }

        val finalPhotoUrl: String? = when {
            removePhoto -> {
                runCatching { photoRef(user.uid).delete().await() }
                null
            }
            newPhotoUri != null -> {
                uploadOrEncodePhoto(context, user.uid, newPhotoUri)
                    ?: return@withContext Result.failure(IllegalStateException("Could not process selected photo"))
            }
            else -> current?.photoUrl
        }

        // Update Firebase Auth profile
        runCatching {
            val builder = UserProfileChangeRequest.Builder().setDisplayName(cleanName)
            if (removePhoto) {
                builder.setPhotoUri(null)
            } else if (!finalPhotoUrl.isNullOrBlank() && finalPhotoUrl.startsWith("http")) {
                builder.setPhotoUri(Uri.parse(finalPhotoUrl))
            }
            user.updateProfile(builder.build()).await()
        }.onFailure {
            Log.w(TAG, "FirebaseAuth updateProfile failed", it)
        }

        val now = System.currentTimeMillis()
        val updated = UserProfile(
            uid = user.uid,
            email = user.email.orEmpty(),
            displayName = cleanName,
            photoUrl = finalPhotoUrl,
            createdAt = current?.createdAt ?: now,
            updatedAt = now
        )

        return@withContext try {
            userDoc(user.uid).set(
                mapOf(
                    "uid" to updated.uid,
                    "email" to updated.email,
                    "displayName" to updated.displayName,
                    "photoUrl" to updated.photoUrl,
                    "updatedAt" to updated.updatedAt
                ),
                SetOptions.merge()
            ).await()
            Result.success(updated)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Compresses the chosen photo and uploads it to Firebase Storage.
     * If Firebase Storage is unavailable or blocked by bucket config, stores a compact
     * Base64 data URI so the photo is still persisted in Firebase Cloud Firestore.
     */
    private suspend fun uploadOrEncodePhoto(context: Context, uid: String, uri: Uri): String? {
        val uploadBytes = compressImage(context, uri, maxDimension = 512, quality = 82) ?: return null

        val storageUrl = runCatching {
            withTimeoutOrNull(8_000L) {
                val ref = photoRef(uid)
                ref.putBytes(uploadBytes).await()
                ref.downloadUrl.await().toString()
            }
        }.onFailure {
            Log.w(TAG, "Firebase Storage upload failed, falling back to Firestore data URI", it)
        }.getOrNull()

        if (!storageUrl.isNullOrBlank()) return storageUrl

        val compactBytes = compressImage(context, uri, maxDimension = 240, quality = 70) ?: uploadBytes
        val base64 = Base64.encodeToString(compactBytes, Base64.NO_WRAP)
        return "data:image/jpeg;base64,$base64"
    }

    private fun compressImage(context: Context, uri: Uri, maxDimension: Int, quality: Int): ByteArray? {
        return runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }

            var sampleSize = 1
            val maxSide = max(boundsOpts.outWidth, boundsOpts.outHeight)
            if (maxSide > maxDimension) {
                while ((maxSide / sampleSize) > maxDimension * 2) {
                    sampleSize *= 2
                }
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@runCatching null

            val scaled = if (max(decoded.width, decoded.height) > maxDimension) {
                val scale = maxDimension.toFloat() / max(decoded.width, decoded.height).toFloat()
                val targetW = (decoded.width * scale).roundToInt().coerceAtLeast(1)
                val targetH = (decoded.height * scale).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val oriented = applyExifOrientation(context, uri, scaled)

            ByteArrayOutputStream().use { baos ->
                oriented.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                oriented.recycle()
                baos.toByteArray()
            }
        }.onFailure {
            Log.e(TAG, "Failed to compress image from uri: $uri", it)
        }.getOrNull()
    }

    private fun applyExifOrientation(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }

        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also {
            if (it !== bitmap) bitmap.recycle()
        }
    }

    private companion object {
        const val TAG = "ProfileRepository"
    }
}
