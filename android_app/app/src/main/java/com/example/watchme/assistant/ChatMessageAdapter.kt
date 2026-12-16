package com.example.watchme.assistant

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.watchme.agent.model.ChatMessage
import com.example.watchme.agent.model.ChatRole
import com.example.watchme.databinding.ItemChatAssistantBinding
import com.example.watchme.databinding.ItemChatErrorBinding
import com.example.watchme.databinding.ItemChatUserBinding
import com.example.watchme.model.MovieInfo

class ChatMessageAdapter(
    private val onViewDetails: (MovieInfo) -> Unit,
    private val onToggleWatchlist: (MovieInfo) -> Unit,
    private val onRetry: (ChatMessage) -> Unit,
    private val onOpenSettings: () -> Unit
) : ListAdapter<ChatMessage, RecyclerView.ViewHolder>(DiffCallback) {

    override fun getItemViewType(position: Int): Int = when (getItem(position).role) {
        ChatRole.USER -> TYPE_USER
        ChatRole.ASSISTANT -> TYPE_ASSISTANT
        ChatRole.ERROR -> TYPE_ERROR
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_USER -> UserViewHolder(ItemChatUserBinding.inflate(inflater, parent, false))
            TYPE_ERROR -> ErrorViewHolder(ItemChatErrorBinding.inflate(inflater, parent, false))
            else -> AssistantViewHolder(
                ItemChatAssistantBinding.inflate(inflater, parent, false),
                onViewDetails,
                onToggleWatchlist
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = getItem(position)
        when (holder) {
            is UserViewHolder -> holder.bind(item)
            is AssistantViewHolder -> holder.bind(item)
            is ErrorViewHolder -> holder.bind(item, onRetry, onOpenSettings)
        }
    }

    class UserViewHolder(private val binding: ItemChatUserBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(msg: ChatMessage) {
            binding.userMsgTv.text = msg.text
        }
    }

    class AssistantViewHolder(
        private val binding: ItemChatAssistantBinding,
        onViewDetails: (MovieInfo) -> Unit,
        onToggleWatchlist: (MovieInfo) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private val recAdapter = RecommendationCardAdapter(onViewDetails, onToggleWatchlist)

        init {
            binding.recommendationsRv.layoutManager = LinearLayoutManager(binding.root.context)
            binding.recommendationsRv.adapter = recAdapter
        }

        fun bind(msg: ChatMessage) {
            binding.assistantMsgTv.text = msg.text

            if (msg.toolTrace.isNotEmpty()) {
                val toolsSummary = msg.toolTrace.joinToString(", ") { it.toolName }.let {
                    "Tools executed (${msg.toolTrace.size}): $it"
                }
                binding.toolTraceTv.text = toolsSummary
                binding.toolTraceTv.isVisible = true
            } else {
                binding.toolTraceTv.isVisible = false
            }

            if (msg.watchProviders.isNotEmpty()) {
                val formatted = msg.watchProviders.joinToString("\n\n") { wp ->
                    val title = wp.movieTitle ?: wp.movieId
                    if (!wp.available || wp.providers.isEmpty()) {
                        "$title (${wp.region}): ${wp.message ?: "No providers available"}"
                    } else {
                        val grouped = wp.providers.groupBy { it.type }
                            .entries
                            .joinToString("\n") { (type, list) ->
                                val label = type.replaceFirstChar { it.uppercase() }
                                "$label: ${list.joinToString(", ") { it.name }}"
                            }
                        "Where to watch $title (${wp.region}):\n$grouped"
                    }
                }
                binding.watchProvidersTv.text = formatted
                binding.watchProvidersTv.isVisible = true
            } else {
                binding.watchProvidersTv.isVisible = false
            }

            binding.recommendationsRv.isVisible = msg.recommendations.isNotEmpty()
            recAdapter.submitList(msg.recommendations)
        }
    }

    class ErrorViewHolder(private val binding: ItemChatErrorBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(
            msg: ChatMessage,
            onRetry: (ChatMessage) -> Unit,
            onOpenSettings: () -> Unit
        ) {
            binding.errorMsgTv.text = msg.text
            binding.retryBtn.isVisible = !msg.failedUserPrompt.isNullOrBlank()
            binding.retryBtn.setOnClickListener { onRetry(msg) }
            val isConfigError = msg.text.contains("Settings", ignoreCase = true) ||
                msg.text.contains("configured", ignoreCase = true) ||
                msg.text.contains("API key", ignoreCase = true)
            binding.errorSettingsBtn.isVisible = isConfigError
            binding.errorSettingsBtn.setOnClickListener { onOpenSettings() }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<ChatMessage>() {
        override fun areItemsTheSame(oldItem: ChatMessage, newItem: ChatMessage): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: ChatMessage, newItem: ChatMessage): Boolean =
            oldItem == newItem
    }

    private companion object {
        const val TYPE_USER = 1
        const val TYPE_ASSISTANT = 2
        const val TYPE_ERROR = 3
    }
}
