package com.example.watchme.utils

import android.util.Base64
import android.widget.ImageView
import coil.load
import coil.request.CachePolicy
import coil.transform.CircleCropTransformation
import com.example.watchme.R

fun ImageView.loadMoviePoster(
    posterUrl: String?,
    placeholderRes: Int = android.R.drawable.ic_menu_report_image,
    errorRes: Int = android.R.drawable.ic_menu_report_image
) {
    if (posterUrl.isNullOrBlank() || posterUrl.equals("N/A", ignoreCase = true)) {
        setImageResource(errorRes)
        return
    }

    load(posterUrl) {
        crossfade(true)
        placeholder(placeholderRes)
        error(errorRes)
        diskCachePolicy(CachePolicy.ENABLED)
        memoryCachePolicy(CachePolicy.ENABLED)
    }
}

/**
 * Loads a user profile photo (HTTPS URL, local content Uri, or Firestore Base64 data URI)
 * into a circular avatar, falling back to [R.drawable.ic_default_avatar] when absent.
 */
fun ImageView.loadProfilePhoto(photoUrl: String?) {
    val clean = photoUrl?.trim()
    if (clean.isNullOrEmpty() || clean.equals("null", ignoreCase = true)) {
        setImageResource(R.drawable.ic_default_avatar)
        return
    }

    if (clean.startsWith("data:image", ignoreCase = true)) {
        val base64Part = clean.substringAfter("base64,", "")
        val bytes = runCatching { Base64.decode(base64Part, Base64.DEFAULT) }.getOrNull()
        if (bytes != null && bytes.isNotEmpty()) {
            load(bytes) {
                crossfade(true)
                transformations(CircleCropTransformation())
                placeholder(R.drawable.ic_default_avatar)
                error(R.drawable.ic_default_avatar)
            }
        } else {
            setImageResource(R.drawable.ic_default_avatar)
        }
        return
    }

    load(clean) {
        crossfade(true)
        transformations(CircleCropTransformation())
        placeholder(R.drawable.ic_default_avatar)
        error(R.drawable.ic_default_avatar)
        diskCachePolicy(CachePolicy.ENABLED)
        memoryCachePolicy(CachePolicy.ENABLED)
    }
}
