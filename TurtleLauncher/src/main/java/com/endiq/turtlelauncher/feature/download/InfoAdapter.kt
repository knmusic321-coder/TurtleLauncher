package com.endiq.turtlelauncher.feature.download

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.google.android.flexbox.FlexboxLayout
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.ItemDownloadInfoBinding
import com.endiq.turtlelauncher.event.value.DownloadPageEvent
import com.endiq.turtlelauncher.feature.download.enums.Classify
import com.endiq.turtlelauncher.feature.download.enums.Platform
import com.endiq.turtlelauncher.feature.download.item.InfoItem
import com.endiq.turtlelauncher.feature.download.item.ModInfoItem
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.ui.fragment.DownloadModFragment
import com.endiq.turtlelauncher.utils.NumberWithUnits
import com.endiq.turtlelauncher.utils.ZHTools
import com.endiq.turtlelauncher.utils.stringutils.StringUtils
import net.endiq.launcher.Tools
import org.greenrobot.eventbus.EventBus
import org.jackhuang.hmcl.ui.versions.ModTranslations
import java.util.Collections
import java.util.Locale
import java.util.StringJoiner
import java.util.TimeZone
import java.util.WeakHashMap


class InfoAdapter(
    private val parentFragment: Fragment?,
    private val listener: CallSearchListener
) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val mViewHolderSet: MutableSet<ViewHolder> = Collections.newSetFromMap(WeakHashMap())
    private var mItems: MutableList<InfoItem> = ArrayList()
    private val selectedProjectKeys = linkedSetOf<String>()
    private var selectionMode = false

    val selectedItems: List<InfoItem>
        get() = mItems.filter { projectKey(it) in selectedProjectKeys }

    fun isInSelectionMode(): Boolean = selectionMode

    @SuppressLint("NotifyDataSetChanged")
    fun clearSelection() {
        if (!selectionMode && selectedProjectKeys.isEmpty()) return
        selectionMode = false
        selectedProjectKeys.clear()
        notifyDataSetChanged()
        listener.onSelectionChanged(emptyList())
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun toggleSelection(item: InfoItem) {
        if (item.classify != Classify.MOD) return
        selectionMode = true
        val key = projectKey(item)
        if (!selectedProjectKeys.add(key)) selectedProjectKeys.remove(key)
        if (selectedProjectKeys.isEmpty()) selectionMode = false
        notifyDataSetChanged()
        listener.onSelectionChanged(selectedItems)
    }

    private fun projectKey(item: InfoItem) = "${item.platform.name}:${item.projectId}"

    override fun onCreateViewHolder(viewGroup: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val layoutInflater = LayoutInflater.from(viewGroup.context)
        val view: View
        when (viewType) {
            VIEW_TYPE_MOD_ITEM -> {
                // Create a new view, which defines the UI of the list item
                return ViewHolder(ItemDownloadInfoBinding.inflate(LayoutInflater.from(viewGroup.context), viewGroup, false))
            }

            VIEW_TYPE_LOADING -> {
                // Create a new view, which is actually just the progress bar
                view = layoutInflater.inflate(R.layout.view_loading, viewGroup, false)
                return LoadingViewHolder(view)
            }

            else -> throw RuntimeException("Unimplemented view type!")
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (getItemViewType(position)) {
            VIEW_TYPE_MOD_ITEM -> (holder as ViewHolder).setStateLimited(mItems[position])
            VIEW_TYPE_LOADING -> listener.loadMoreResult()
            else -> throw RuntimeException("Unimplemented view type!")
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        (holder as? ViewHolder)?.cancelPendingAvatarLongPress()
        super.onViewRecycled(holder)
    }

    override fun getItemCount(): Int {
        if (listener.isLastPage() || mItems.isEmpty()) return mItems.size
        return mItems.size + 1
    }

    override fun getItemViewType(position: Int): Int {
        if (position < mItems.size) return VIEW_TYPE_MOD_ITEM
        return VIEW_TYPE_LOADING
    }

    @SuppressLint("NotifyDataSetChanged")
    fun setItems(item: List<InfoItem>) {
        this.mItems.clear()
        this.mItems.addAll(item)
        val availableKeys = mItems.map(::projectKey).toSet()
        selectedProjectKeys.retainAll(availableKeys)
        if (selectedProjectKeys.isEmpty()) selectionMode = false
        notifyDataSetChanged()
        listener.onSelectionChanged(selectedItems)
    }

    inner class ViewHolder(val binding: ItemDownloadInfoBinding) : RecyclerView.ViewHolder(binding.root) {
        private val mContext = binding.root.context
        private val avatarHandler = Handler(Looper.getMainLooper())
        private val avatarTouchSlop = ViewConfiguration.get(mContext).scaledTouchSlop
        private var item: InfoItem? = null
        private var pendingAvatarLongPress: Runnable? = null
        private var avatarLongPressTriggered = false
        private var avatarMoved = false
        private var avatarDownX = 0f
        private var avatarDownY = 0f

        init {
            mViewHolderSet.add(this)
            binding.thumbnailImageview.setOnTouchListener { view, event -> handleAvatarTouch(view, event) }
        }

        fun cancelPendingAvatarLongPress() {
            pendingAvatarLongPress?.let(avatarHandler::removeCallbacks)
            pendingAvatarLongPress = null
        }

        private fun handleAvatarTouch(view: View, event: MotionEvent): Boolean {
            val touchedItem = item ?: return false
            if (touchedItem.classify != Classify.MOD) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pendingAvatarLongPress?.let(avatarHandler::removeCallbacks)
                    avatarLongPressTriggered = false
                    avatarMoved = false
                    avatarDownX = event.x
                    avatarDownY = event.y
                    val touchedKey = projectKey(touchedItem)
                    val runnable = Runnable {
                        if (item?.let(::projectKey) == touchedKey) {
                            avatarLongPressTriggered = true
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            toggleSelection(touchedItem)
                        }
                    }
                    pendingAvatarLongPress = runnable
                    avatarHandler.postDelayed(runnable, 2_000L)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.abs(event.x - avatarDownX) > avatarTouchSlop ||
                        kotlin.math.abs(event.y - avatarDownY) > avatarTouchSlop
                    ) {
                        avatarMoved = true
                        pendingAvatarLongPress?.let(avatarHandler::removeCallbacks)
                        pendingAvatarLongPress = null
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    pendingAvatarLongPress?.let(avatarHandler::removeCallbacks)
                    pendingAvatarLongPress = null
                    if (avatarLongPressTriggered || avatarMoved) return true
                    if (selectionMode) toggleSelection(touchedItem)
                    else binding.root.performClick()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    pendingAvatarLongPress?.let(avatarHandler::removeCallbacks)
                    pendingAvatarLongPress = null
                    return true
                }
            }
            return true
        }

        @SuppressLint("CheckResult")
        fun setStateLimited(item: InfoItem) {
            cancelPendingAvatarLongPress()
            this.item = item
            val mod = ModTranslations.getTranslationsByRepositoryType(item.classify)
                .getModByCurseForgeId(item.slug)

            binding.apply {
                parentFragment?.let { fragment ->
                    val openDetail = {
                        EventBus.getDefault().post(DownloadPageEvent.RecyclerEnableEvent(false))

                        val infoViewModel = ViewModelProvider(fragment.requireActivity())[InfoViewModel::class.java]
                        infoViewModel.infoItem = item.copy()
                        infoViewModel.platformHelper = item.platform.helper.copy()

                        ZHTools.swapFragmentWithAnim(fragment, DownloadModFragment::class.java, DownloadModFragment.TAG, null)
                    }
                    root.setOnClickListener {
                        if (selectionMode && item.classify == Classify.MOD) toggleSelection(item)
                        else openDetail()
                    }
                    // In selection mode both row targets select; otherwise this opens details.
                    installButton.setOnClickListener {
                        if (selectionMode && item.classify == Classify.MOD) toggleSelection(item)
                        else openDetail()
                    }
                }

                val isSelectedForBatch = projectKey(item) in selectedProjectKeys
                thumbnailImageview.alpha = if (isSelectedForBatch) 0.48f else 1f
                if (selectionMode && item.classify == Classify.MOD) {
                    installButton.text = mContext.getString(
                        if (isSelectedForBatch) R.string.download_selection_selected else R.string.download_selection_select
                    )
                } else {
                    installButton.text = mContext.getString(R.string.download_info_install)
                }

                titleTextview.text =
                    if (ZHTools.areaChecks("zh")) {
                        mod?.displayName ?: item.title
                    } else {
                        item.title
                    }
                descriptionTextview.text = item.description
                platformImageview.setImageDrawable(getPlatformIcon(item.platform))
                platformTextview.text = item.platform.pName
                // Set the category.
                categoriesLayout.removeAllViews()
                item.category.forEach { item ->
                    addCategoryView(categoriesLayout, mContext.getString(item.resNameID))
                }
                // Set the label.
                tagsLayout.removeAllViews()

                val downloadCount = NumberWithUnits.formatNumberWithUnit(item.downloadCount, ZHTools.isEnglish(mContext))
                tagsLayout.addView(getTagTextView(mContext, R.string.download_info_downloads, downloadCount))

                item.author?.let {
                    val authorSJ = StringJoiner(", ")
                    for (s in it) {
                        authorSJ.add(s)
                    }
                    tagsLayout.addView(getTagTextView(mContext, R.string.download_info_author, authorSJ.toString()))
                }

                tagsLayout.addView(getTagTextView(mContext, R.string.download_info_date, StringUtils.formatDate(item.uploadDate, Locale.getDefault(), TimeZone.getDefault())))
                if (item is ModInfoItem) {
                    val modloaderSJ = StringJoiner(", ")
                    for (s in item.modloaders) {
                        modloaderSJ.add(s.loaderName)
                    }
                    val modloaderText = if (modloaderSJ.length() > 0) modloaderSJ.toString()
                    else mContext.getString(R.string.generic_unknown)
                    tagsLayout.addView(getTagTextView(mContext, R.string.download_info_modloader, modloaderText))
                }

                item.iconUrl?.apply {
                    Glide.with(mContext).load(this).apply {
                        if (!AllSettings.resourceImageCache.getValue()) diskCacheStrategy(DiskCacheStrategy.NONE)
                    }.into(thumbnailImageview)
                }
            }
            binding.tagsLayout
        }

        private fun getPlatformIcon(platform: Platform): Drawable? {
            return when (platform) {
                Platform.MODRINTH -> ContextCompat.getDrawable(mContext, R.drawable.ic_modrinth)
                Platform.CURSEFORGE -> ContextCompat.getDrawable(mContext, R.drawable.ic_curseforge)
            }
        }

        private fun addCategoryView(layout: FlexboxLayout, text: String) {
            val textView = createCategoryView(mContext)
            textView.text = text
            textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, Tools.dpToPx(9F))
            layout.addView(textView)
        }
    }

    /**
     * The view holder used to hold the progress bar at the end of the list
     */
    private class LoadingViewHolder(view: View) : RecyclerView.ViewHolder(view)

    /**
     * @see com.endiq.turtlelauncher.ui.fragment.download.AbstractResourceDownloadFragment
     */
    interface CallSearchListener {
        /**
         * Used to decide whether the current search results are the last page.
         * On the last page the loading view is hidden and no further results are requested.
         */
        fun isLastPage(): Boolean

        /**
         * Request more results.
         */
        fun loadMoreResult()

        /** Called when the avatar long-press multi-select set changes. */
        fun onSelectionChanged(selectedItems: List<InfoItem>) {}
    }

    companion object {
        private const val VIEW_TYPE_MOD_ITEM = 0
        private const val VIEW_TYPE_LOADING = 1

        @JvmStatic
        fun createCategoryView(context: Context): TextView {
            return TextView(context).apply {
                id = View.generateViewId()
                layoutParams = ViewGroup.MarginLayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = context.resources.getDimensionPixelSize(R.dimen._4sdp)
                    val verticalMargin = context.resources.getDimensionPixelSize(R.dimen._1sdp)
                    topMargin = verticalMargin
                    bottomMargin = verticalMargin
                }
                background = ContextCompat.getDrawable(context, R.drawable.background_mod_category)
            }
        }

        @JvmStatic
        fun getTagTextView(context: Context, string: Int, value: String): TextView {
            val textView = TextView(context)
            textView.text = StringUtils.insertSpace(context.getString(string), value)
            val layoutParams = FlexboxLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            layoutParams.setMargins(0, 0, Tools.dpToPx(10f).toInt(), 0)
            textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, Tools.dpToPx(9F))
            textView.layoutParams = layoutParams
            return textView
        }
    }
}
