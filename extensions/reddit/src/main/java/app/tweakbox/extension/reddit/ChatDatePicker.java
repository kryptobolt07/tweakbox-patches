package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.accent;
import static app.tweakbox.extension.reddit.ChatSearchUi.attribute;
import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.icon;
import static app.tweakbox.extension.reddit.ChatSearchUi.string;
import static app.tweakbox.extension.reddit.ChatSearchUi.text;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;

/**
 * Standalone Reddit-themed Bottom Sheet Calendar picker (On / Before / After / Between).
 * Uses a constant-height stage with dedicated Month (4x3) and Year (4x3, 12-year page) sub-screens
 * equipped with a Back button so sheet dimensions never jump across months or picker views.
 */
final class ChatDatePicker {
    private enum Mode { ON, BEFORE, AFTER, BETWEEN }
    private enum Screen { CALENDAR, MONTHS, YEARS }

    interface Callback {
        void onDateApplied(ChatQuery.FilterSpec next, boolean added);
        void onDateDismissed();
    }

    private final Context context;
    private final ViewGroup overlayHost;
    private FrameLayout scrim;
    private Runnable onBackAction;

    ChatDatePicker(Context context, ViewGroup overlayHost) {
        this.context = context;
        this.overlayHost = overlayHost;
    }

    boolean isOpen() {
        return scrim != null;
    }

    boolean handleBack() {
        if (scrim == null) return false;
        if (onBackAction != null) {
            onBackAction.run();
            return true;
        }
        dismiss();
        return true;
    }

    void dismiss() {
        if (scrim != null && scrim.getParent() == overlayHost) {
            overlayHost.removeView(scrim);
        }
        scrim = null;
        onBackAction = null;
    }

    void show(ChatQuery.FilterSpec current, Set<LocalDate> activeDays, Callback callback) {
        dismiss();
        final Set<LocalDate> days = activeDays == null ? Collections.emptySet() : activeDays;
        final int brand = accent(context);
        final int brandSoft = Color.argb(0x28, Color.red(brand), Color.green(brand), Color.blue(brand));
        final int surface = color(context, "rdt_body_color");
        final int field = color(context, "rdt_field_color");
        final int fg = color(context, "rdt_body_text_color");
        final int meta = color(context, "rdt_meta_text_color");
        final int line = color(context, "rdt_line_color");
        final LocalDate today = LocalDate.now();
        final Locale locale = context.getResources().getConfiguration().getLocales().get(0);

        final Mode[] mode = {Mode.ON};
        final Screen[] screen = {Screen.CALENDAR};
        final LocalDate[] primary = {null};
        final LocalDate[] secondary = {null};

        if (current.dateOn != null && current.dateRangeEnd != null && !current.dateRangeEnd.equals(current.dateOn)) {
            mode[0] = Mode.BETWEEN;
            primary[0] = current.dateOn;
            secondary[0] = current.dateRangeEnd;
        } else if (current.dateOn != null) {
            mode[0] = Mode.ON;
            primary[0] = current.dateOn;
        } else if (current.dateBefore != null && current.dateAfter != null) {
            mode[0] = Mode.BETWEEN;
            primary[0] = current.dateAfter.plusDays(1);
            secondary[0] = current.dateBefore.minusDays(1);
        } else if (current.dateBefore != null) {
            mode[0] = Mode.BEFORE;
            primary[0] = current.dateBefore;
        } else if (current.dateAfter != null) {
            mode[0] = Mode.AFTER;
            primary[0] = current.dateAfter;
        }
        final java.util.TreeSet<LocalDate> picked = new java.util.TreeSet<>();
        if (mode[0] == Mode.ON) picked.addAll(current.days);
        final YearMonth[] shownMonth = {YearMonth.from(primary[0] != null ? primary[0] : today)};
        final int[] yearPageEnd = {today.getYear()};

        scrim = new FrameLayout(context);
        scrim.setBackgroundColor(Color.argb(0x66, 0, 0, 0));
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> {
            dismiss();
            callback.onDateDismissed();
        });

        LinearLayout sheet = new LinearLayout(context);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setColor(surface);
        float topRadius = dp(context, 20);
        sheetBg.setCornerRadii(new float[]{topRadius, topRadius, topRadius, topRadius, 0, 0, 0, 0});
        sheet.setBackground(sheetBg);
        sheet.setElevation(dp(context, 16));
        sheet.setClickable(true);

        // Drag handle pill (stays stationary across all screens)
        View handle = new View(context);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(line);
        handleBg.setCornerRadius(dp(context, 2));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(context, 36), dp(context, 4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.topMargin = dp(context, 10);
        handleLp.bottomMargin = dp(context, 4);
        sheet.addView(handle, handleLp);

        // Fixed-height stage hosting both the main calendar screen and the Month/Year sub-screen.
        // Because both screens live inside the same FrameLayout (and Calendar always has 6 week rows),
        // the bottom sheet never changes size when switching months or entering Month/Year selection.
        FrameLayout stage = new FrameLayout(context);
        sheet.addView(stage, new LinearLayout.LayoutParams(-1, -2));

        // ---- Screen 1: Main Calendar Screen ----
        LinearLayout calendarScreen = new LinearLayout(context);
        calendarScreen.setOrientation(LinearLayout.VERTICAL);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPaddingRelative(dp(context, 18), dp(context, 4), dp(context, 18), dp(context, 8));

        TextView titleView = text(context, "Body");
        titleView.setText(string(context, "menu_date"));
        titleView.setTypeface(titleView.getTypeface(), Typeface.BOLD);
        titleView.setTextColor(fg);
        header.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1));

        TextView statusView = text(context, "Body.Small");
        statusView.setTextColor(brand);
        statusView.setTypeface(statusView.getTypeface(), Typeface.BOLD);
        statusView.setSingleLine(true);
        header.addView(statusView);
        calendarScreen.addView(header);

        // Segmented mode bar: On | Before | After | Between
        LinearLayout modeRow = new LinearLayout(context);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable segBg = new GradientDrawable();
        segBg.setColor(field);
        segBg.setCornerRadius(dp(context, 20));
        modeRow.setBackground(segBg);
        modeRow.setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3));
        LinearLayout.LayoutParams modeRowLp = new LinearLayout.LayoutParams(-1, dp(context, 40));
        modeRowLp.setMargins(dp(context, 16), dp(context, 2), dp(context, 16), dp(context, 10));
        calendarScreen.addView(modeRow, modeRowLp);

        Mode[] allModes = {Mode.ON, Mode.BEFORE, Mode.AFTER, Mode.BETWEEN};
        String[] modeKeys = {"on", "before", "after", "between"};
        TextView[] modeButtons = new TextView[allModes.length];

        // 1-tap quick range presets
        LinearLayout presetsRow = new LinearLayout(context);
        presetsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams presetsLp = new LinearLayout.LayoutParams(-1, -2);
        presetsLp.setMargins(dp(context, 16), 0, dp(context, 16), dp(context, 10));
        calendarScreen.addView(presetsRow, presetsLp);

        // Navigation bar: <   [December ▾]  [2026 ▾]   >
        LinearLayout navBar = new LinearLayout(context);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setGravity(Gravity.CENTER_VERTICAL);
        navBar.setPaddingRelative(dp(context, 10), 0, dp(context, 10), dp(context, 4));

        ImageButton prevMonthBtn = navButton("icon_chevron_left", fg);
        navBar.addView(prevMonthBtn, new LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)));

        LinearLayout centerSelectors = new LinearLayout(context);
        centerSelectors.setOrientation(LinearLayout.HORIZONTAL);
        centerSelectors.setGravity(Gravity.CENTER);

        TextView monthChip = selectorButton(fg, field);
        centerSelectors.addView(monthChip, new LinearLayout.LayoutParams(-2, dp(context, 36), 1f));

        TextView yearChip = selectorButton(fg, field);
        LinearLayout.LayoutParams yearLp = new LinearLayout.LayoutParams(-2, dp(context, 36));
        yearLp.setMarginStart(dp(context, 8));
        centerSelectors.addView(yearChip, yearLp);
        navBar.addView(centerSelectors, new LinearLayout.LayoutParams(0, -2, 1));

        ImageButton nextMonthBtn = navButton("icon_chevron_right", fg);
        navBar.addView(nextMonthBtn, new LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)));
        calendarScreen.addView(navBar);

        // Weekday header
        LinearLayout weekHeader = new LinearLayout(context);
        weekHeader.setOrientation(LinearLayout.HORIZONTAL);
        weekHeader.setPaddingRelative(dp(context, 12), 0, dp(context, 12), dp(context, 4));
        DayOfWeek[] daysOfWeek = {
                DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY
        };
        for (DayOfWeek dow : daysOfWeek) {
            TextView w = text(context, "Meta");
            w.setText(dow.getDisplayName(TextStyle.SHORT_STANDALONE, locale).substring(0, 2));
            w.setTextColor(meta);
            w.setTypeface(w.getTypeface(), Typeface.BOLD);
            w.setGravity(Gravity.CENTER);
            weekHeader.addView(w, new LinearLayout.LayoutParams(0, dp(context, 24), 1f));
        }
        calendarScreen.addView(weekHeader);

        // Fixed 6-row day grid (always 6 x 40dp = 240dp so month transitions never resize the sheet)
        LinearLayout dayGrid = new LinearLayout(context);
        dayGrid.setOrientation(LinearLayout.VERTICAL);
        dayGrid.setPaddingRelative(dp(context, 12), 0, dp(context, 12), dp(context, 8));
        calendarScreen.addView(dayGrid);

        View rule = new View(context);
        rule.setBackgroundColor(line);
        calendarScreen.addView(rule, new LinearLayout.LayoutParams(-1, Math.max(1, dp(context, 1) / 2)));

        // Footer
        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPaddingRelative(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 18));

        boolean hasActive = current.dateOn != null || current.dateBefore != null || current.dateAfter != null;
        if (hasActive) {
            TextView clearBtn = text(context, "Body.Small");
            clearBtn.setText(string(context, "clear_recent"));
            clearBtn.setTextColor(brand);
            clearBtn.setTypeface(clearBtn.getTypeface(), Typeface.BOLD);
            clearBtn.setGravity(Gravity.CENTER);
            clearBtn.setMinHeight(dp(context, 44));
            clearBtn.setPaddingRelative(dp(context, 12), 0, dp(context, 12), 0);
            clearBtn.setBackgroundResource(attribute(context, android.R.attr.selectableItemBackground));
            clearBtn.setOnClickListener(v -> {
                dismiss();
                callback.onDateApplied(clearDate(current), false);
            });
            footer.addView(clearBtn);
        }

        footer.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));

        TextView cancelBtn = text(context, "Body.Small");
        cancelBtn.setText(string(context, "cancel"));
        cancelBtn.setTextColor(meta);
        cancelBtn.setTypeface(cancelBtn.getTypeface(), Typeface.BOLD);
        cancelBtn.setGravity(Gravity.CENTER);
        cancelBtn.setMinHeight(dp(context, 44));
        cancelBtn.setPaddingRelative(dp(context, 16), 0, dp(context, 16), 0);
        cancelBtn.setBackgroundResource(attribute(context, android.R.attr.selectableItemBackground));
        cancelBtn.setOnClickListener(v -> {
            dismiss();
            callback.onDateDismissed();
        });
        footer.addView(cancelBtn);

        TextView applyBtn = text(context, "Body.Small");
        applyBtn.setText(string(context, "apply"));
        applyBtn.setTextColor(Color.WHITE);
        applyBtn.setTypeface(applyBtn.getTypeface(), Typeface.BOLD);
        applyBtn.setGravity(Gravity.CENTER);
        applyBtn.setMinHeight(dp(context, 42));
        applyBtn.setPaddingRelative(dp(context, 24), 0, dp(context, 24), 0);
        GradientDrawable applyBg = new GradientDrawable();
        applyBg.setColor(brand);
        applyBg.setCornerRadius(dp(context, 21));
        applyBtn.setBackground(applyBg);
        LinearLayout.LayoutParams applyLp = new LinearLayout.LayoutParams(-2, dp(context, 42));
        applyLp.setMarginStart(dp(context, 8));
        footer.addView(applyBtn, applyLp);
        calendarScreen.addView(footer);

        stage.addView(calendarScreen, new FrameLayout.LayoutParams(-1, -2));

        // ---- Screen 2: Dedicated Month / Year Sub-Screen (fills exact same stage height!) ----
        LinearLayout subScreen = new LinearLayout(context);
        subScreen.setOrientation(LinearLayout.VERTICAL);
        subScreen.setBackgroundColor(surface);
        subScreen.setClickable(true);
        subScreen.setVisibility(View.GONE);

        LinearLayout subHeader = new LinearLayout(context);
        subHeader.setOrientation(LinearLayout.HORIZONTAL);
        subHeader.setGravity(Gravity.CENTER_VERTICAL);
        subHeader.setPaddingRelative(dp(context, 6), dp(context, 2), dp(context, 18), dp(context, 6));

        ImageButton backBtn = navButton("icon_arrow_back_24", fg);
        backBtn.setContentDescription(context.getText(string(context, "action_back")));
        subHeader.addView(backBtn, new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)));

        TextView subTitle = text(context, "Body");
        subTitle.setTypeface(subTitle.getTypeface(), Typeface.BOLD);
        subTitle.setTextColor(fg);
        subHeader.addView(subTitle, new LinearLayout.LayoutParams(0, -2, 1));
        subScreen.addView(subHeader);

        View subRule = new View(context);
        subRule.setBackgroundColor(line);
        subScreen.addView(subRule, new LinearLayout.LayoutParams(-1, Math.max(1, dp(context, 1) / 2)));

        // Sub-screen pager bar (<  2026  > or <  2015 – 2026  >)
        LinearLayout subNav = new LinearLayout(context);
        subNav.setOrientation(LinearLayout.HORIZONTAL);
        subNav.setGravity(Gravity.CENTER_VERTICAL);
        subNav.setPaddingRelative(dp(context, 10), dp(context, 12), dp(context, 10), dp(context, 8));

        ImageButton subPrevBtn = navButton("icon_chevron_left", fg);
        subNav.addView(subPrevBtn, new LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)));

        TextView subRangeLabel = text(context, "Body");
        subRangeLabel.setTypeface(subRangeLabel.getTypeface(), Typeface.BOLD);
        subRangeLabel.setTextColor(fg);
        subRangeLabel.setGravity(Gravity.CENTER);
        subNav.addView(subRangeLabel, new LinearLayout.LayoutParams(0, -2, 1));

        ImageButton subNextBtn = navButton("icon_chevron_right", fg);
        subNav.addView(subNextBtn, new LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)));
        subScreen.addView(subNav);

        LinearLayout subGrid = new LinearLayout(context);
        subGrid.setOrientation(LinearLayout.VERTICAL);
        subGrid.setGravity(Gravity.CENTER_VERTICAL);
        subGrid.setPaddingRelative(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 24));
        subScreen.addView(subGrid, new LinearLayout.LayoutParams(-1, 0, 1f));

        // MATCH_PARENT height ensures subScreen always matches calendarScreen's exact measured height!
        stage.addView(subScreen, new FrameLayout.LayoutParams(-1, -1));

        final Runnable[] render = new Runnable[1];
        final Runnable returnToCalendar = () -> {
            screen[0] = Screen.CALENDAR;
            render[0].run();
        };
        backBtn.setOnClickListener(v -> returnToCalendar.run());

        onBackAction = () -> {
            if (screen[0] != Screen.CALENDAR) {
                returnToCalendar.run();
            } else {
                dismiss();
                callback.onDateDismissed();
            }
        };

        render[0] = () -> {
            YearMonth maxYm = YearMonth.from(today);
            boolean onSub = screen[0] != Screen.CALENDAR;
            // Keep calendarScreen INVISIBLE (not GONE) when on subScreen so stage height stays 100% locked!
            calendarScreen.setVisibility(onSub ? View.INVISIBLE : View.VISIBLE);
            subScreen.setVisibility(onSub ? View.VISIBLE : View.GONE);

            if (onSub) {
                subGrid.removeAllViews();
                if (screen[0] == Screen.YEARS) {
                    subTitle.setText(string(context, "select_year"));
                    int startYear = yearPageEnd[0] - 11;
                    subRangeLabel.setText(startYear + " – " + yearPageEnd[0]);
                    subNextBtn.setEnabled(yearPageEnd[0] < today.getYear());
                    subNextBtn.setAlpha(subNextBtn.isEnabled() ? 1f : 0.28f);

                    for (int r = 0; r < 4; r++) {
                        LinearLayout row = new LinearLayout(context);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        for (int c = 0; c < 3; c++) {
                            int y = startYear + r * 3 + c;
                            boolean future = y > today.getYear();
                            boolean sel = y == shownMonth[0].getYear();
                            TextView cell = gridChoiceCell(String.valueOf(y), sel, future, brand, fg, field);
                            if (!future) {
                                cell.setOnClickListener(v -> {
                                    int clampedMonth = (y == today.getYear()
                                            && shownMonth[0].getMonthValue() > today.getMonthValue())
                                            ? today.getMonthValue() : shownMonth[0].getMonthValue();
                                    shownMonth[0] = YearMonth.of(y, clampedMonth);
                                    screen[0] = Screen.CALENDAR;
                                    render[0].run();
                                });
                            }
                            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(context, 52), 1f);
                            lp.setMargins(dp(context, 6), dp(context, 6), dp(context, 6), dp(context, 6));
                            row.addView(cell, lp);
                        }
                        subGrid.addView(row);
                    }
                } else {
                    subTitle.setText(string(context, "select_month"));
                    subRangeLabel.setText(String.valueOf(shownMonth[0].getYear()));
                    subNextBtn.setEnabled(shownMonth[0].getYear() < today.getYear());
                    subNextBtn.setAlpha(subNextBtn.isEnabled() ? 1f : 0.28f);

                    for (int r = 0; r < 4; r++) {
                        LinearLayout row = new LinearLayout(context);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        for (int c = 0; c < 3; c++) {
                            int mNum = r * 3 + c + 1;
                            YearMonth ym = YearMonth.of(shownMonth[0].getYear(), mNum);
                            boolean future = ym.isAfter(maxYm);
                            boolean sel = ym.equals(shownMonth[0]);
                            String label = Month.of(mNum).getDisplayName(TextStyle.SHORT_STANDALONE, locale);
                            TextView cell = gridChoiceCell(label, sel, future, brand, fg, field);
                            if (!future) {
                                cell.setOnClickListener(v -> {
                                    shownMonth[0] = ym;
                                    screen[0] = Screen.CALENDAR;
                                    render[0].run();
                                });
                            }
                            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(context, 52), 1f);
                            lp.setMargins(dp(context, 6), dp(context, 6), dp(context, 6), dp(context, 6));
                            row.addView(cell, lp);
                        }
                        subGrid.addView(row);
                    }
                }
                return;
            }

            // Render Main Calendar Screen
            for (int i = 0; i < allModes.length; i++) {
                boolean sel = allModes[i] == mode[0];
                TextView btn = modeButtons[i];
                if (sel) {
                    GradientDrawable activeBg = new GradientDrawable();
                    activeBg.setColor(brand);
                    activeBg.setCornerRadius(dp(context, 17));
                    btn.setBackground(activeBg);
                    btn.setTextColor(Color.WHITE);
                } else {
                    btn.setBackground(null);
                    btn.setTextColor(meta);
                }
            }

            if (mode[0] == Mode.BETWEEN) {
                if (primary[0] == null) statusView.setText(string(context, "pick_start"));
                else if (secondary[0] == null) {
                    statusView.setText(formatDate(primary[0], locale) + " → "
                            + context.getString(string(context, "select_end_date")));
                } else {
                    statusView.setText(formatDate(primary[0], locale) + " → " + formatDate(secondary[0], locale));
                }
            } else if (primary[0] == null) {
                statusView.setText(string(context, "pick_day"));
            } else {
                String pfx = context.getString(string(context,
                        mode[0] == Mode.BEFORE ? "before" : (mode[0] == Mode.AFTER ? "after" : "on")));
                statusView.setText(pfx + " " + formatDate(primary[0], locale)
                        + (mode[0] == Mode.ON && picked.size() > 1 ? " +" + (picked.size() - 1) : ""));
            }

            boolean canApply = primary[0] != null;
            applyBtn.setEnabled(canApply);
            applyBtn.setAlpha(canApply ? 1f : 0.4f);

            String monthName = shownMonth[0].getMonth().getDisplayName(TextStyle.FULL_STANDALONE, locale);
            monthChip.setText(monthName);
            yearChip.setText(String.valueOf(shownMonth[0].getYear()));

            nextMonthBtn.setEnabled(shownMonth[0].isBefore(maxYm));
            nextMonthBtn.setAlpha(nextMonthBtn.isEnabled() ? 1f : 0.28f);

            dayGrid.removeAllViews();
            LocalDate firstOfMonth = shownMonth[0].atDay(1);
            int startOffset = firstOfMonth.getDayOfWeek().getValue() % 7;
            int daysInMonth = shownMonth[0].lengthOfMonth();
            int dayNum = 1 - startOffset;

            // Always render all 6 week rows so sheet height stays strictly identical across every month!
            for (int r = 0; r < 6; r++) {
                LinearLayout weekRow = new LinearLayout(context);
                weekRow.setOrientation(LinearLayout.HORIZONTAL);
                for (int c = 0; c < 7; c++, dayNum++) {
                    FrameLayout cell = new FrameLayout(context);
                    if (dayNum >= 1 && dayNum <= daysInMonth) {
                        LocalDate cellDate = shownMonth[0].atDay(dayNum);
                        boolean isFuture = cellDate.isAfter(today);
                        boolean isPrimary = mode[0] == Mode.ON ? picked.contains(cellDate) : cellDate.equals(primary[0]);
                        boolean isSecondary = mode[0] == Mode.BETWEEN && cellDate.equals(secondary[0]);
                        boolean isEndpoint = isPrimary || isSecondary;
                        boolean isInRange = false;
                        if (mode[0] == Mode.BETWEEN && primary[0] != null && secondary[0] != null) {
                            isInRange = cellDate.isAfter(primary[0]) && cellDate.isBefore(secondary[0]);
                        } else if (mode[0] == Mode.BEFORE && primary[0] != null) {
                            isInRange = cellDate.isBefore(primary[0]);
                        } else if (mode[0] == Mode.AFTER && primary[0] != null) {
                            isInRange = cellDate.isAfter(primary[0]) && !isFuture;
                        }
                        boolean isToday = cellDate.equals(today);
                        boolean hasActivity = days.contains(cellDate);

                        if (isInRange) {
                            View band = new View(context);
                            band.setBackgroundColor(brandSoft);
                            cell.addView(band, new FrameLayout.LayoutParams(-1, dp(context, 34), Gravity.CENTER));
                        }

                        TextView dayView = text(context, "Body.Small");
                        dayView.setText(String.valueOf(dayNum));
                        dayView.setGravity(Gravity.CENTER);
                        if (isEndpoint) {
                            GradientDrawable circle = new GradientDrawable();
                            circle.setShape(GradientDrawable.OVAL);
                            circle.setColor(brand);
                            dayView.setBackground(circle);
                            dayView.setTextColor(Color.WHITE);
                            dayView.setTypeface(dayView.getTypeface(), Typeface.BOLD);
                        } else if (isToday) {
                            GradientDrawable ring = new GradientDrawable();
                            ring.setShape(GradientDrawable.OVAL);
                            ring.setColor(Color.TRANSPARENT);
                            ring.setStroke(dp(context, 1), brand);
                            dayView.setBackground(ring);
                            dayView.setTextColor(brand);
                            dayView.setTypeface(dayView.getTypeface(), Typeface.BOLD);
                        } else {
                            dayView.setTextColor(fg);
                            if (isFuture) dayView.setAlpha(0.28f);
                        }
                        cell.addView(dayView, new FrameLayout.LayoutParams(dp(context, 34), dp(context, 34), Gravity.CENTER));

                        if (hasActivity && !isFuture) {
                            View dot = new View(context);
                            GradientDrawable dotBg = new GradientDrawable();
                            dotBg.setShape(GradientDrawable.OVAL);
                            dotBg.setColor(isEndpoint ? Color.WHITE : brand);
                            dot.setBackground(dotBg);
                            FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(
                                    dp(context, 4), dp(context, 4), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                            dotLp.bottomMargin = dp(context, 2);
                            cell.addView(dot, dotLp);
                        }

                        if (!isFuture) {
                            cell.setBackgroundResource(attribute(context, android.R.attr.selectableItemBackgroundBorderless));
                            cell.setOnClickListener(v -> {
                                if (mode[0] == Mode.ON) {
                                    if (!picked.add(cellDate)) picked.remove(cellDate);
                                    primary[0] = picked.isEmpty() ? null : picked.first();
                                } else if (mode[0] == Mode.BETWEEN) {
                                    if (primary[0] == null || secondary[0] != null) {
                                        primary[0] = cellDate;
                                        secondary[0] = null;
                                    } else if (cellDate.isBefore(primary[0])) {
                                        secondary[0] = primary[0];
                                        primary[0] = cellDate;
                                    } else {
                                        secondary[0] = cellDate;
                                    }
                                } else {
                                    primary[0] = cellDate;
                                    secondary[0] = null;
                                }
                                render[0].run();
                            });
                        }
                    }
                    weekRow.addView(cell, new LinearLayout.LayoutParams(0, dp(context, 40), 1f));
                }
                dayGrid.addView(weekRow);
            }
        };

        for (int i = 0; i < allModes.length; i++) {
            final Mode target = allModes[i];
            TextView btn = text(context, "Meta");
            btn.setText(string(context, modeKeys[i]));
            btn.setTypeface(btn.getTypeface(), Typeface.BOLD);
            btn.setGravity(Gravity.CENTER);
            btn.setSingleLine(true);
            btn.setOnClickListener(v -> {
                if (target == Mode.ON && mode[0] != Mode.ON) {
                    if (picked.isEmpty() && primary[0] != null) picked.add(primary[0]);
                    primary[0] = picked.isEmpty() ? null : picked.first();
                }
                mode[0] = target;
                if (target != Mode.BETWEEN) secondary[0] = null;
                render[0].run();
            });
            modeButtons[i] = btn;
            modeRow.addView(btn, new LinearLayout.LayoutParams(0, -1, 1f));
        }

        addPresetChip(presetsRow, context.getString(string(context, "today")), field, fg, () -> {
            dismiss();
            callback.onDateApplied(current.withOn(today, null), true);
        });
        addPresetChip(presetsRow, context.getString(string(context, "yesterday")), field, fg, () -> {
            dismiss();
            callback.onDateApplied(current.withOn(today.minusDays(1), null), true);
        });
        addPresetChip(presetsRow, context.getString(string(context, "last_7_days")), field, fg, () -> {
            dismiss();
            callback.onDateApplied(current.withOn(today.minusDays(6), today), true);
        });
        addPresetChip(presetsRow, context.getString(string(context, "last_30_days")), field, fg, () -> {
            dismiss();
            callback.onDateApplied(current.withOn(today.minusDays(29), today), true);
        });

        monthChip.setOnClickListener(v -> {
            screen[0] = Screen.MONTHS;
            render[0].run();
        });
        yearChip.setOnClickListener(v -> {
            int y = shownMonth[0].getYear();
            int end = today.getYear();
            while (end - 11 > y) end -= 12;
            yearPageEnd[0] = end;
            screen[0] = Screen.YEARS;
            render[0].run();
        });

        prevMonthBtn.setOnClickListener(v -> {
            shownMonth[0] = shownMonth[0].minusMonths(1);
            render[0].run();
        });
        nextMonthBtn.setOnClickListener(v -> {
            YearMonth maxYm = YearMonth.from(today);
            YearMonth next = shownMonth[0].plusMonths(1);
            shownMonth[0] = next.isAfter(maxYm) ? maxYm : next;
            render[0].run();
        });

        subPrevBtn.setOnClickListener(v -> {
            if (screen[0] == Screen.YEARS) {
                yearPageEnd[0] -= 12;
            } else {
                shownMonth[0] = shownMonth[0].minusYears(1);
            }
            render[0].run();
        });
        subNextBtn.setOnClickListener(v -> {
            YearMonth maxYm = YearMonth.from(today);
            if (screen[0] == Screen.YEARS) {
                yearPageEnd[0] = Math.min(today.getYear(), yearPageEnd[0] + 12);
            } else {
                YearMonth next = shownMonth[0].plusYears(1);
                shownMonth[0] = next.isAfter(maxYm) ? maxYm : next;
            }
            render[0].run();
        });

        applyBtn.setOnClickListener(v -> {
            if (primary[0] == null) return;
            ChatQuery.FilterSpec next;
            switch (mode[0]) {
                case BEFORE:
                    next = clearDate(current).withBefore(primary[0]);
                    break;
                case AFTER:
                    next = clearDate(current).withAfter(primary[0]);
                    break;
                case BETWEEN:
                    LocalDate end = secondary[0] != null ? secondary[0] : primary[0];
                    next = current.withOn(primary[0], end.equals(primary[0]) ? null : end);
                    break;
                case ON:
                default:
                    next = current.withDays(picked);
                    break;
            }
            dismiss();
            callback.onDateApplied(next, true);
        });

        render[0].run();

        scrim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        overlayHost.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        sheet.setTranslationY(dp(context, 260));
        sheet.animate().translationY(0f).setDuration(220)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    private ImageButton navButton(String iconName, int tint) {
        ImageButton btn = new ImageButton(context);
        btn.setImageResource(icon(context, iconName));
        btn.setImageTintList(ColorStateList.valueOf(tint));
        btn.setBackgroundResource(attribute(context, android.R.attr.selectableItemBackgroundBorderless));
        return btn;
    }

    private TextView selectorButton(int fg, int bgColor) {
        TextView btn = text(context, "Body.Small");
        btn.setTypeface(btn.getTypeface(), Typeface.BOLD);
        btn.setTextColor(fg);
        btn.setGravity(Gravity.CENTER);
        btn.setSingleLine(true);
        btn.setEllipsize(android.text.TextUtils.TruncateAt.END);
        btn.setPaddingRelative(dp(context, 10), 0, dp(context, 8), 0);
        android.graphics.drawable.Drawable arrow = context.getDrawable(icon(context, "icon_chevron_down")).mutate();
        arrow.setTint(fg);
        arrow.setBounds(0, 0, dp(context, 16), dp(context, 16));
        btn.setCompoundDrawablesRelative(null, null, arrow, null);
        btn.setCompoundDrawablePadding(dp(context, 4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(context, 18));
        bg.setStroke(Math.max(1, dp(context, 1)), (fg & 0x00ffffff) | 0x24000000);
        btn.setBackground(bg);
        btn.setClipToOutline(true);
        btn.setForeground(context.getDrawable(attribute(context, android.R.attr.selectableItemBackground)));
        return btn;
    }

    private TextView gridChoiceCell(String label, boolean selected, boolean disabled,
                                    int brand, int fg, int fieldBg) {
        TextView cell = text(context, "Body");
        cell.setText(label);
        cell.setGravity(Gravity.CENTER);
        cell.setTypeface(cell.getTypeface(), selected ? Typeface.BOLD : Typeface.NORMAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(context, 14));
        if (selected) {
            bg.setColor(brand);
            cell.setBackground(bg);
            cell.setTextColor(Color.WHITE);
        } else {
            bg.setColor(disabled ? Color.TRANSPARENT : fieldBg);
            cell.setBackground(bg);
            cell.setTextColor(fg);
            cell.setAlpha(disabled ? 0.28f : 1f);
            if (!disabled) {
                cell.setForeground(context.getDrawable(attribute(context, android.R.attr.selectableItemBackground)));
            }
        }
        return cell;
    }

    private void addPresetChip(LinearLayout parent, String label, int bgColor, int textColor, Runnable onClick) {
        TextView chip = text(context, "Meta");
        chip.setText(label);
        chip.setTextColor(textColor);
        chip.setTypeface(chip.getTypeface(), Typeface.BOLD);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setMinHeight(dp(context, 34));
        chip.setPaddingRelative(dp(context, 8), dp(context, 4), dp(context, 8), dp(context, 4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(context, 17));
        chip.setBackground(bg);
        chip.setForeground(context.getDrawable(attribute(context, android.R.attr.selectableItemBackground)));
        chip.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(context, 34), 1f);
        if (parent.getChildCount() > 0) lp.setMarginStart(dp(context, 6));
        parent.addView(chip, lp);
    }

    private static ChatQuery.FilterSpec clearDate(ChatQuery.FilterSpec current) {
        return current.withDays(java.util.Collections.emptySet());
    }

    private static String formatDate(LocalDate date, Locale locale) {
        String pattern = date.getYear() != LocalDate.now().getYear() ? "MMM d, yyyy" : "MMM d";
        return date.format(DateTimeFormatter.ofPattern(pattern, locale));
    }
}
