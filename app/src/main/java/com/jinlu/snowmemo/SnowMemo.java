package com.jinlu.snowmemo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * SnowMemo · v1.0
 *
 * 一张便签，写完朝任意方向「发牌」式一甩，就飞上去挂在顶部挂栏。
 * 一轮最多挂 66 张，满了可以开启新一轮（旧的自动取下收进「全部」）。
 */
public class SnowMemo extends Activity {

    // ================================================================ 数据

    /** 一条便签 */
    public static class Note {
        public String id = "";
        public String text = "";
        public int color = 0;
        public long createdAt = 0L;
        public boolean hung = false;     // 是否挂在挂栏上
        public int round = 1;            // 属于第几轮
        public boolean archived = false; // 往轮被取下的旧便签

        public Note() {
        }

        public Note(String id, String text, int color) {
            this.id = id;
            this.text = text;
            this.color = color;
            this.createdAt = System.currentTimeMillis();
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("text", text);
                o.put("color", color);
                o.put("createdAt", createdAt);
                o.put("hung", hung);
                o.put("round", round);
                o.put("archived", archived);
            } catch (Exception ignored) {
            }
            return o;
        }

        public static Note fromJson(JSONObject o) {
            Note n = new Note();
            n.id = o.optString("id", "");
            n.text = o.optString("text", "");
            n.color = o.optInt("color", 0);
            n.createdAt = o.optLong("createdAt", 0L);
            n.hung = o.optBoolean("hung", false);
            n.round = o.optInt("round", 1);
            n.archived = o.optBoolean("archived", false);
            return n;
        }
    }

    /** 本地存储（SharedPreferences + JSON） */
    public static class Store {

        public static final int MAX_PER_ROUND = 66;

        /** 便签纸配色 */
        public static final int[] PAPER = {
                0xFFFFF3C4, // 奶黄
                0xFFFFE1E9, // 樱粉
                0xFFD9F2E6, // 薄荷
                0xFFE5E1FF, // 薰衣草
                0xFFFFE7CC, // 蜜桃
                0xFFDCEFFF, // 天空蓝
        };

        private static final String PREF = "snow_memo_v1";
        private static final String KEY_NOTES = "notes";
        private static final String KEY_ROUND = "round";

        private static SharedPreferences sp(Context c) {
            return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        }

        public static List<Note> load(Context c) {
            List<Note> list = new ArrayList<>();
            String raw = sp(c).getString(KEY_NOTES, "");
            if (raw == null || raw.length() == 0) return list;
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) list.add(Note.fromJson(o));
                }
            } catch (Exception ignored) {
            }
            return list;
        }

        public static void save(Context c, List<Note> notes) {
            JSONArray arr = new JSONArray();
            for (Note n : notes) arr.put(n.toJson());
            sp(c).edit().putString(KEY_NOTES, arr.toString()).apply();
        }

        public static int round(Context c) {
            return sp(c).getInt(KEY_ROUND, 1);
        }

        public static void setRound(Context c, int r) {
            sp(c).edit().putInt(KEY_ROUND, r).apply();
        }

        /** 当前轮挂在挂栏上的便签 */
        public static List<Note> hungCards(Context c, List<Note> notes) {
            int r = round(c);
            List<Note> out = new ArrayList<>();
            for (Note x : notes) if (x.hung && x.round == r) out.add(x);
            return out;
        }

        public static String newId() {
            return System.currentTimeMillis() + "_" + (int) (Math.random() * 100000);
        }

        public static int paperColor(int index) {
            return PAPER[Math.abs(index) % PAPER.length];
        }
    }

    /** 小工具 */
    public static class Ui {

        public static float dp(Context c, float v) {
            return v * c.getResources().getDisplayMetrics().density;
        }

        /** 有点手写味道的字体，取不到就退回系统字体 */
        public static Typeface hand() {
            Typeface t = Typeface.create("casual", Typeface.NORMAL);
            return t == null ? Typeface.DEFAULT : t;
        }

        public static String fmt(long time) {
            return new SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(new Date(time));
        }
    }

    // ================================================================ 顶部挂栏

    /**
     * 挂栏：像一根晾衣绳，把便签一张张夹在上面。
     * 可以左右滑动，点一下便签可以查看 / 取下。
     */
    public static class Bar extends View {

        public interface OnCardTap {
            void onTap(Note note);
        }

        private final List<Note> cards = new ArrayList<>();
        private int max = Store.MAX_PER_ROUND;
        private OnCardTap tap;

        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        private float scroll = 0f;
        private float maxScroll = 0f;
        private float downX, startScroll;
        private boolean dragging, moved;
        private int tapIndex = -1;

        private final float cardW, cardH, gap, railY;

        public Bar(Context c) {
            this(c, null);
        }

        public Bar(Context c, AttributeSet a) {
            super(c, a);
            float d = c.getResources().getDisplayMetrics().density;
            cardW = 84 * d;
            cardH = 62 * d;
            gap = 9 * d;
            railY = 14 * d;
            tp.setTextSize(8.5f * d);
            tp.setTypeface(Ui.hand());
        }

        public void setOnCardTap(OnCardTap l) {
            tap = l;
        }

        public void setData(List<Note> list, int max) {
            cards.clear();
            if (list != null) cards.addAll(list);
            this.max = max;
            clampScroll();
            invalidate();
        }

        private float dp(float v) {
            return v * getResources().getDisplayMetrics().density;
        }

        /** 最新挂上去那张便签的屏幕坐标中心（飞入动画的落点） */
        public float[] latestCardCenter() {
            int[] loc = new int[2];
            getLocationInWindow(loc);
            int n = cards.size();
            float x = getWidth() / 2f;
            if (n > 0) {
                float cx = dp(14) + (n - 1) * (cardW + gap) + cardW / 2f - scroll;
                x = Math.min(Math.max(cx, cardW / 2f), Math.max(cardW / 2f, getWidth() - cardW / 2f));
            }
            return new float[]{loc[0] + x, loc[1] + railY + dp(20) + cardH / 2f};
        }

        private float contentWidth() {
            return cards.size() * (cardW + gap) + dp(28);
        }

        private void clampScroll() {
            maxScroll = Math.max(0f, contentWidth() - getWidth());
            if (scroll > maxScroll) scroll = maxScroll;
            if (scroll < 0f) scroll = 0f;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();

            // 挂杆
            p.setColor(0x40000000);
            r.set(dp(16), railY + dp(2), w - dp(16), railY + dp(5));
            canvas.drawRoundRect(r, dp(2), dp(2), p);
            p.setColor(0x99FFFFFF);
            r.set(dp(16), railY, w - dp(16), railY + dp(3));
            canvas.drawRoundRect(r, dp(2), dp(2), p);

            if (cards.isEmpty()) {
                tp.setColor(0x88FFFFFF);
                tp.setTextAlign(Paint.Align.CENTER);
                canvas.drawText("把写好的便签甩出去，就会挂在这里", w / 2f, railY + dp(48), tp);
                return;
            }

            clampScroll();

            for (int i = 0; i < cards.size(); i++) {
                float left = dp(14) + i * (cardW + gap) - scroll;
                if (left + cardW < -dp(20) || left > w + dp(20)) continue;
                Note n = cards.get(i);
                float top = railY + dp(20);
                float cx = left + cardW / 2f;
                float angle = ((i * 37) % 7 - 3) * 0.9f; // 每张略歪一点点

                // 挂绳 + 小夹子
                p.setColor(0x66FFFFFF);
                p.setStrokeWidth(dp(1));
                canvas.drawLine(cx, railY + dp(2), cx, top + dp(1), p);
                p.setColor(0xCCFFFFFF);
                r.set(cx - dp(4), railY + dp(1), cx + dp(4), railY + dp(9));
                canvas.drawRoundRect(r, dp(2), dp(2), p);

                canvas.save();
                canvas.rotate(angle, cx, top + cardH / 2f);

                // 影 + 纸
                p.setColor(0x33000000);
                r.set(left + dp(1), top + dp(3), left + cardW + dp(1), top + cardH + dp(3));
                canvas.drawRoundRect(r, dp(6), dp(6), p);
                p.setColor(n.color);
                r.set(left, top, left + cardW, top + cardH);
                canvas.drawRoundRect(r, dp(6), dp(6), p);

                // 纸上横线
                p.setColor(0x2A000000);
                p.setStrokeWidth(dp(0.8f));
                for (int k = 1; k <= 3; k++) {
                    float y = top + dp(14) + k * dp(13);
                    if (y < top + cardH - dp(6)) {
                        canvas.drawLine(left + dp(7), y, left + cardW - dp(7), y, p);
                    }
                }

                drawPreview(canvas, n.text, left + dp(7), top + dp(13), cardW - dp(14));
                canvas.restore();
            }

            // 右上角计数
            String cnt = cards.size() + "/" + max;
            tp.setTextAlign(Paint.Align.RIGHT);
            tp.setColor(0xCCFFFFFF);
            float bw = tp.measureText(cnt) + dp(14);
            p.setColor(0x33FFFFFF);
            r.set(w - bw - dp(10), railY + dp(1), w - dp(10), railY + dp(17));
            canvas.drawRoundRect(r, dp(8), dp(8), p);
            canvas.drawText(cnt, w - dp(17), railY + dp(13), tp);
        }

        private void drawPreview(Canvas c, String text, float x, float y, float maxW) {
            tp.setTextAlign(Paint.Align.LEFT);
            if (text == null || text.length() == 0) {
                tp.setColor(0x55000000);
                c.drawText("（空便签）", x, y, tp);
                return;
            }
            tp.setColor(0xDD3A2E33);
            String s = text.replace("\n", " ");
            int perLine = Math.max(4, (int) (maxW / tp.measureText("字")));
            int idx = 0, lines = 0;
            float ly = y;
            while (idx < s.length() && lines < 3) {
                int end = Math.min(s.length(), idx + perLine);
                c.drawText(s.substring(idx, end), x, ly, tp);
                idx = end;
                ly += dp(13);
                lines++;
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    startScroll = scroll;
                    dragging = true;
                    moved = false;
                    tapIndex = indexAt(e.getX());
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (dragging) {
                        float dx = e.getX() - downX;
                        if (Math.abs(dx) > dp(6)) moved = true;
                        scroll = startScroll - dx;
                        clampScroll();
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    dragging = false;
                    if (!moved && tap != null) {
                        int idx = indexAt(e.getX());
                        if (idx >= 0 && idx == tapIndex && idx < cards.size()) {
                            tap.onTap(cards.get(idx));
                        }
                    }
                    tapIndex = -1;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    tapIndex = -1;
                    return true;
            }
            return super.onTouchEvent(e);
        }

        private int indexAt(float x) {
            float local = x + scroll - dp(14);
            if (local < 0) return -1;
            int idx = (int) (local / (cardW + gap));
            if (idx < 0 || idx >= cards.size()) return -1;
            if (local - idx * (cardW + gap) > cardW) return -1;
            return idx;
        }
    }

    // ================================================================ 便签纸

    /**
     * 便签纸卡片：纸张质感（阴影 / 横线 / 胶带），
     * 并且负责「发牌」手势 —— 往任意方向一甩就飞出去。
     */
    public static class Card extends FrameLayout {

        public interface Listener {
            void onDragStarted();

            void onDragging(float dx, float dy);

            void onFlingOut(float dx, float dy);

            void onSnapBack();
        }

        private Listener listener;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        private int paperColor = 0xFFFFF3C4;

        private float downX, downY;
        private boolean dragging;
        private VelocityTracker vt;
        private final int slop;
        private final float flingDist;

        public Card(Context c) {
            this(c, null);
        }

        public Card(Context c, AttributeSet a) {
            super(c, a);
            float d = c.getResources().getDisplayMetrics().density;
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
            flingDist = 78 * d;
        }

        public void setListener(Listener l) {
            listener = l;
        }

        public void setPaperColor(int color) {
            paperColor = color;
            invalidate();
        }

        public void reset() {
            animate().translationX(0).translationY(0).rotation(0).alpha(1f)
                    .scaleX(1f).scaleY(1f).setDuration(160).start();
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float d = getResources().getDisplayMetrics().density;

            // 两层阴影
            p.setColor(0x26000000);
            r.set(4 * d, 7 * d, w - 2 * d, h - 1 * d);
            canvas.drawRoundRect(r, 16 * d, 16 * d, p);
            p.setColor(0x1A000000);
            r.set(0, 3 * d, w - 4 * d, h - 4 * d);
            canvas.drawRoundRect(r, 16 * d, 16 * d, p);

            // 纸
            p.setColor(paperColor);
            r.set(0, 0, w, h - 3 * d);
            canvas.drawRoundRect(r, 16 * d, 16 * d, p);

            // 淡横线
            p.setColor(0x1F000000);
            p.setStrokeWidth(1f);
            float y = 46 * d;
            while (y < h - 18 * d) {
                canvas.drawLine(18 * d, y, w - 18 * d, y, p);
                y += 27 * d;
            }

            // 顶部胶带
            p.setColor(0x59FFFFFF);
            r.set(w / 2f - 34 * d, -9 * d, w / 2f + 34 * d, 12 * d);
            canvas.drawRoundRect(r, 4 * d, 4 * d, p);

            super.dispatchDraw(canvas);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    dragging = false;
                    if (vt == null) vt = VelocityTracker.obtain();
                    vt.clear();
                    vt.addMovement(e);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (vt != null) vt.addMovement(e);
                    float dx = e.getX() - downX;
                    float dy = e.getY() - downY;
                    if (!dragging && Math.hypot(dx, dy) > slop * 1.3f) {
                        dragging = true;
                        if (listener != null) listener.onDragStarted();
                        return true;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    break;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (!dragging) return super.onTouchEvent(e);
            float d = getResources().getDisplayMetrics().density;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getX() - downX;
                    float dy = e.getY() - downY;
                    float dist = (float) Math.hypot(dx, dy);
                    float scale = 1f - Math.min(0.08f, dist / (900 * d));
                    setTranslationX(dx);
                    setTranslationY(dy);
                    setRotation(dx * 0.035f);
                    setScaleX(scale);
                    setScaleY(scale);
                    if (listener != null) listener.onDragging(dx, dy);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    float dx = e.getX() - downX;
                    float dy = e.getY() - downY;
                    float dist = (float) Math.hypot(dx, dy);
                    float speed = 0f;
                    if (vt != null) {
                        vt.computeCurrentVelocity(1000);
                        speed = (float) Math.hypot(vt.getXVelocity(), vt.getYVelocity());
                        vt.recycle();
                        vt = null;
                    }
                    dragging = false;
                    if (dist > flingDist || speed > 1400f) {
                        if (listener != null) listener.onFlingOut(dx, dy);
                    } else {
                        reset();
                        if (listener != null) listener.onSnapBack();
                    }
                    return true;
                }
            }
            return true;
        }
    }

    // ================================================================ 页面

    private final List<Note> notes = new ArrayList<>();

    private Bar bar;
    private Card card;
    private EditText input;
    private TextView roundLabel;
    private TextView countLabel;
    private TextView tip;
    private FrameLayout cardStage;

    private int paperIndex = 0;
    private boolean flying = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        notes.addAll(Store.load(this));
        setContentView(buildUi());
        refreshBar();
        applyPaper();
    }

    private View buildUi() {
        float d = Ui.dp(this, 1);
        int pad = (int) (16 * d);

        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF2A2233, 0xFF4A3A55, 0xFF7C5E7B}));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, (int) (30 * d), pad, (int) (10 * d));

        // 标题行
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("SnowMemo");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(19);
        title.setTypeface(Ui.hand(), Typeface.BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        roundLabel = new TextView(this);
        roundLabel.setTextColor(0xF2FFFFFF);
        roundLabel.setTextSize(11.5f);
        roundLabel.setPadding((int) (10 * d), (int) (4 * d), (int) (10 * d), (int) (4 * d));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0x33FFFFFF);
        pill.setCornerRadius(20 * d);
        roundLabel.setBackground(pill);
        head.addView(roundLabel);
        col.addView(head);

        // 顶部挂栏
        bar = new Bar(this);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (126 * d));
        hlp.topMargin = (int) (6 * d);
        col.addView(bar, hlp);
        bar.setOnCardTap(new Bar.OnCardTap() {
            @Override
            public void onTap(Note note) {
                showNoteDialog(note);
            }
        });

        countLabel = new TextView(this);
        countLabel.setTextColor(0xCCFFFFFF);
        countLabel.setTextSize(11f);
        countLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(countLabel);

        // 便签舞台
        cardStage = new FrameLayout(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        slp.topMargin = (int) (8 * d);
        slp.bottomMargin = (int) (8 * d);
        col.addView(cardStage, slp);

        // 底下压着的两张“影子纸”
        for (int i = 2; i >= 1; i--) {
            View ghost = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setColor(0x2EFFFFFF);
            g.setCornerRadius(16 * d);
            ghost.setBackground(g);
            FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            int off = (int) (i * 7 * d);
            glp.setMargins(off, off, off, 0);
            ghost.setRotation(i == 2 ? 2.2f : -1.6f);
            cardStage.addView(ghost, glp);
        }

        // 主便签
        card = new Card(this);
        cardStage.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        input = new EditText(this);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setHint("今天想写点什么…");
        input.setHintTextColor(0x553A2E33);
        input.setTextColor(0xFF3A2E33);
        input.setTextSize(17);
        input.setTypeface(Ui.hand());
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setPadding((int) (20 * d), (int) (18 * d), (int) (20 * d), (int) (18 * d));
        input.setLineSpacing(10 * d, 1f);
        card.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        card.setListener(new Card.Listener() {
            @Override
            public void onDragStarted() {
                hideKeyboard();
            }

            @Override
            public void onDragging(float dx, float dy) {
                float dist = (float) Math.hypot(dx, dy);
                float alpha = Math.max(0.35f, 1f - dist / Ui.dp(SnowMemo.this, 420));
                card.setAlpha(alpha);
                tip.setAlpha(Math.min(1f, alpha + 0.3f));
            }

            @Override
            public void onFlingOut(float dx, float dy) {
                flingOut(dx, dy);
            }

            @Override
            public void onSnapBack() {
                card.setAlpha(1f);
                tip.setAlpha(1f);
            }
        });

        // 底部：提示 + 按钮
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);

        tip = new TextView(this);
        tip.setText("写好后朝任意方向一甩 →");
        tip.setTextColor(0xCCFFFFFF);
        tip.setTextSize(11.5f);
        bottom.addView(tip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView colorBtn = miniButton("换颜色");
        colorBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                paperIndex++;
                applyPaper();
            }
        });
        bottom.addView(colorBtn);

        TextView hangBtn = miniButton("挂上去");
        hangBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                flingOut(0, -1);
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = (int) (8 * d);
        bottom.addView(hangBtn, blp);

        TextView allBtn = miniButton("全部");
        allBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAllDialog();
            }
        });
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp2.leftMargin = (int) (8 * d);
        bottom.addView(allBtn, blp2);

        col.addView(bottom);

        root.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
    }

    private TextView miniButton(String text) {
        float d = Ui.dp(this, 1);
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(12f);
        t.setGravity(Gravity.CENTER);
        t.setPadding((int) (12 * d), (int) (7 * d), (int) (12 * d), (int) (7 * d));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x2EFFFFFF);
        g.setCornerRadius(18 * d);
        g.setStroke((int) (1 * d), 0x33FFFFFF);
        t.setBackground(g);
        return t;
    }

    private void applyPaper() {
        card.setPaperColor(Store.paperColor(paperIndex));
    }

    // ---------------------------------------------------------------- 刷新

    private void refreshBar() {
        int round = Store.round(this);
        List<Note> hung = Store.hungCards(this, notes);
        bar.setData(hung, Store.MAX_PER_ROUND);
        roundLabel.setText("第 " + round + " 轮");
        int left = Store.MAX_PER_ROUND - hung.size();
        countLabel.setText("本轮已挂 " + hung.size() + " / " + Store.MAX_PER_ROUND
                + (left > 0 ? "，还能挂 " + left + " 张" : "，本轮已满"));
    }

    // ---------------------------------------------------------------- 甩出去

    private void flingOut(float dx, float dy) {
        if (flying) return;
        final String text = input.getText().toString().trim();
        if (text.length() == 0) {
            Toast.makeText(this, "先写点内容，再把它甩出去吧～", Toast.LENGTH_SHORT).show();
            card.reset();
            card.setAlpha(1f);
            return;
        }

        if (Store.hungCards(this, notes).size() >= Store.MAX_PER_ROUND) {
            card.reset();
            card.setAlpha(1f);
            askNewRound();
            return;
        }

        flying = true;
        card.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);

        float w = cardStage.getWidth();
        float h = cardStage.getHeight();
        float len = (float) Math.hypot(dx, dy);
        if (len < 1f) {
            dx = 0;
            dy = -1;
            len = 1f;
        }
        final float tX = dx / len * (w + 320);
        final float tY = dy / len * (h + 320);
        final float rot = dx >= 0 ? 18f : -18f;

        card.animate()
                .translationX(tX)
                .translationY(tY)
                .rotation(rot)
                .alpha(0f)
                .scaleX(0.82f).scaleY(0.82f)
                .setDuration(230)
                .setInterpolator(new AccelerateDecelerateInterpolator())
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        commitNote(text);
                    }
                })
                .start();
    }

    private void commitNote(String text) {
        Note n = new Note(Store.newId(), text, Store.paperColor(paperIndex));
        n.round = Store.round(this);
        n.hung = true;
        notes.add(n);
        Store.save(this, notes);
        refreshBar();
        flyInToBar(n.color);

        // 复位，换一张新纸继续写
        card.setTranslationX(0);
        card.setTranslationY(0);
        card.setRotation(0);
        card.setScaleX(1f);
        card.setScaleY(1f);
        card.setAlpha(1f);
        input.setText("");
        paperIndex++;
        applyPaper();
        flying = false;

        if (Store.hungCards(this, notes).size() >= Store.MAX_PER_ROUND) {
            askNewRound();
        } else {
            tip.setText("挂上去一张，继续写吧 →");
        }
    }

    /** 一张小纸片从便签飞到挂栏上的动画 */
    private void flyInToBar(int color) {
        final ViewGroup root = (ViewGroup) findViewById(android.R.id.content);
        final float d = Ui.dp(this, 1);

        final View fly = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(10 * d);
        fly.setBackground(g);

        int[] stageLoc = new int[2];
        cardStage.getLocationInWindow(stageLoc);
        int[] rootLoc = new int[2];
        root.getLocationInWindow(rootLoc);

        final int cw = (int) (56 * d);
        final int ch = (int) (42 * d);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(cw, ch);
        lp.leftMargin = stageLoc[0] - rootLoc[0] + cardStage.getWidth() / 2 - cw / 2;
        lp.topMargin = stageLoc[1] - rootLoc[1] + cardStage.getHeight() / 2 - ch / 2;
        root.addView(fly, lp);

        float[] target = bar.latestCardCenter();
        float tX = target[0] - rootLoc[0] - cw / 2f - lp.leftMargin;
        float tY = target[1] - rootLoc[1] - ch / 2f - lp.topMargin;

        fly.setScaleX(1.1f);
        fly.setScaleY(1.1f);
        fly.animate().translationX(tX).translationY(tY).scaleX(0.62f).scaleY(0.62f)
                .rotation(8f).setDuration(340)
                .setInterpolator(new AccelerateDecelerateInterpolator())
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        root.removeView(fly);
                    }
                }).start();
    }

    // ---------------------------------------------------------------- 66 张满了

    private void askNewRound() {
        final int round = Store.round(this);
        new AlertDialog.Builder(this)
                .setTitle("本轮 66 张挂满了")
                .setMessage("第 " + round + " 轮的挂栏已经叠满 66 张便签。\n要开始新的一轮吗？旧的会从挂栏取下来，收进「全部」里。")
                .setPositiveButton("开始新一轮", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        startNewRound();
                    }
                })
                .setNegativeButton("先不", null)
                .show();
    }

    private void startNewRound() {
        int round = Store.round(this);
        for (Note n : notes) {
            if (n.hung && n.round == round) {
                n.hung = false;
                n.archived = true;
            }
        }
        Store.setRound(this, round + 1);
        Store.save(this, notes);
        refreshBar();
        Toast.makeText(this, "第 " + (round + 1) + " 轮开始啦", Toast.LENGTH_SHORT).show();
        tip.setText("新一轮开始，写点什么吧 →");
    }

    // ---------------------------------------------------------------- 对话框

    private void showNoteDialog(final Note note) {
        float d = Ui.dp(this, 1);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (18 * d), (int) (20 * d), (int) (4 * d));

        TextView t = new TextView(this);
        t.setText(note.text);
        t.setTextSize(16.5f);
        t.setTextColor(0xFF3A2E33);
        t.setTypeface(Ui.hand());
        t.setBackgroundColor(note.color);
        t.setPadding((int) (16 * d), (int) (14 * d), (int) (16 * d), (int) (14 * d));
        box.addView(t);

        TextView meta = new TextView(this);
        meta.setText("第 " + note.round + " 轮 · " + Ui.fmt(note.createdAt));
        meta.setTextColor(0xFF777777);
        meta.setTextSize(11.5f);
        meta.setPadding(0, (int) (10 * d), 0, 0);
        box.addView(meta);

        new AlertDialog.Builder(this)
                .setTitle("这张便签")
                .setView(box)
                .setPositiveButton("取下", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        note.hung = false;
                        note.archived = true;
                        Store.save(SnowMemo.this, notes);
                        refreshBar();
                        Toast.makeText(SnowMemo.this, "已取下，收进「全部」", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showAllDialog() {
        float d = Ui.dp(this, 1);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (16 * d), (int) (12 * d), (int) (16 * d), (int) (6 * d));

        if (notes.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("还没有便签哦，写第一张吧～");
            t.setTextSize(14);
            t.setTextColor(0xFF555555);
            box.addView(t);
        } else {
            for (int i = notes.size() - 1; i >= 0; i--) {
                Note n = notes.get(i);
                TextView t = new TextView(this);
                String state = n.hung ? "挂着" : "已收起";
                t.setText("第" + n.round + "轮 · " + state + " · " + Ui.fmt(n.createdAt) + "\n" + n.text);
                t.setTextSize(13);
                t.setTextColor(0xFF333333);
                t.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
                GradientDrawable g = new GradientDrawable();
                g.setColor(n.color);
                g.setCornerRadius(10 * d);
                t.setBackground(g);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = (int) (8 * d);
                box.addView(t, lp);
            }
        }

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("全部便签（" + notes.size() + "）")
                .setView(sv)
                .setPositiveButton("开始新一轮", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        startNewRound();
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void hideKeyboard() {
        View v = getCurrentFocus();
        if (v != null) {
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        notes.clear();
        notes.addAll(Store.load(this));
        refreshBar();
    }
}
