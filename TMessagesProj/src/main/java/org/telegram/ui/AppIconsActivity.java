package org.telegram.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AdaptiveIconImageView;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class AppIconsActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private final List<LauncherIconController.LauncherIcon> icons = new ArrayList<>(Arrays.asList(LauncherIconController.LauncherIcon.values()));
    private RecyclerListView listView;

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.showBulletin);
        return true;
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.showBulletin);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.showBulletin && args.length > 1 && args[0] instanceof Integer && (Integer) args[0] == Bulletin.TYPE_APP_ICON && listView != null && listView.getAdapter() != null) {
            listView.getAdapter().notifyDataSetChanged();
        }
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);

        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(LocaleController.getString(R.string.AppIcon));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        FrameLayout frameLayout = new FrameLayout(context);
        fragmentView = frameLayout;

        listView = new RecyclerListView(context);
        listView.setLayoutManager(new GridLayoutManager(context, 3));
        listView.setVerticalScrollBarEnabled(false);
        listView.setPadding(AndroidUtilities.dp(12), 0, AndroidUtilities.dp(12), AndroidUtilities.dp(12));
        listView.setClipToPadding(false);
        listView.setAdapter(new IconsAdapter());
        listView.setOnItemClickListener((view, position) -> {
            LauncherIconController.LauncherIcon icon = icons.get(position);
            if (LauncherIconController.isEnabled(icon)) {
                return;
            }
            LauncherIconController.setIcon(icon);
            listView.getAdapter().notifyDataSetChanged();
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.showBulletin, Bulletin.TYPE_APP_ICON, icon);
        });
        frameLayout.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        return fragmentView;
    }

    private class IconsAdapter extends RecyclerView.Adapter<IconHolder> {

        @NonNull
        @Override
        public IconHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new IconHolder(parent.getContext());
        }

        @Override
        public void onBindViewHolder(@NonNull IconHolder holder, int position) {
            holder.bind(icons.get(position), LauncherIconController.isEnabled(icons.get(position)));
        }

        @Override
        public int getItemCount() {
            return icons.size();
        }
    }

    private class IconHolder extends RecyclerView.ViewHolder {
        private final IconCell cell;
        private final AdaptiveIconImageView iconView;
        private final TextView titleView;
        private final TextView authorView;

        IconHolder(Context context) {
            super(new IconCell(context));
            cell = (IconCell) itemView;
            cell.setOrientation(LinearLayout.VERTICAL);

            iconView = new AdaptiveIconImageView(context);
            iconView.setPadding(AndroidUtilities.dp(4), AndroidUtilities.dp(4), AndroidUtilities.dp(4), AndroidUtilities.dp(4));
            cell.addView(iconView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, AndroidUtilities.dp(64)));

            titleView = new TextView(context);
            titleView.setSingleLine();
            titleView.setEllipsize(TextUtils.TruncateAt.END);
            titleView.setGravity(Gravity.CENTER_HORIZONTAL);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            ThemeBind.textColor(titleView, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
            cell.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 2, 6, 2, 0));

            authorView = new TextView(context);
            authorView.setSingleLine();
            authorView.setEllipsize(TextUtils.TruncateAt.END);
            authorView.setGravity(Gravity.CENTER_HORIZONTAL);
            authorView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
            ThemeBind.textColor(authorView, Theme.key_windowBackgroundWhiteHintText, getResourceProvider());
            cell.addView(authorView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 2, 1, 2, 2));
        }

        void bind(LauncherIconController.LauncherIcon icon, boolean selected) {
            iconView.setBackgroundResource(icon.background);
            iconView.setForeground(icon.foreground);
            titleView.setText(LocaleController.getString(icon.title));
            if (icon.author == null) {
                authorView.setVisibility(View.GONE);
            } else {
                authorView.setVisibility(View.VISIBLE);
                authorView.setText(icon.author);
            }
            cell.setSelectedIcon(selected);
        }
    }

    private class IconCell extends LinearLayout implements Theme.Colorable {
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean iconSelected;

        IconCell(Context context) {
            super(context);
            setWillNotDraw(false);
            setPadding(0, AndroidUtilities.dp(10), 0, AndroidUtilities.dp(10));
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(Math.max(2, AndroidUtilities.dp(1f)));
        }

        void setSelectedIcon(boolean selected) {
            iconSelected = selected;
            strokePaint.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundWhiteValueText, getResourceProvider()), selected ? 0xFF : 0x40));
            invalidate();
        }

        @Override
        public void updateColors() {
            setSelectedIcon(iconSelected);
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            View icon = getChildAt(0);
            float stroke = strokePaint.getStrokeWidth();
            AndroidUtilities.rectTmp.set(icon.getLeft() + stroke, icon.getTop() + stroke, icon.getRight() - stroke, icon.getBottom() - stroke);
            canvas.drawRoundRect(AndroidUtilities.rectTmp, AndroidUtilities.dp(AdaptiveIconImageView.ICONS_ROUND_RADIUS), AndroidUtilities.dp(AdaptiveIconImageView.ICONS_ROUND_RADIUS), strokePaint);
        }
    }
}
