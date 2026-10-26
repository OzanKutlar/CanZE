package lu.fisch.canze.widgets;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import lu.fisch.canze.activities.MainActivity;

/**
 * Background of the HUD call card: the caller's photo, centre-cropped, heavily blurred and
 * darkened, with a red glow on the decline (left) half and a green glow on the answer
 * (right) half. The blur runs once per photo on a 32 px field (three box-blur passes) and
 * is stretched with bilinear filtering, so it needs no API 31 RenderEffect.
 */
public class CallBackdropView extends View {

    private static final int FIELD_SIZE = 32;
    private static final int BLUR_RADIUS = 3;
    private static final int BLUR_PASSES = 3;
    private static final int BASE_COLOR = 0xFF0B0F19;
    private static final int DIM_COLOR = 0xB8000000;
    private static final int DECLINE_TINT = 0x66FF1744;
    private static final int DECLINE_CLEAR = 0x00FF1744;
    private static final int ACCEPT_TINT = 0x6600E676;
    private static final int ACCEPT_CLEAR = 0x0000E676;

    private final Paint fieldPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint dimPaint = new Paint();
    private final Paint declinePaint = new Paint();
    private final Paint acceptPaint = new Paint();
    private final Rect fieldSource = new Rect();
    private final RectF bounds = new RectF();
    private final RectF leftHalf = new RectF();
    private final RectF rightHalf = new RectF();

    private Bitmap sourcePhoto;
    private Bitmap field;

    public CallBackdropView(Context context) {
        super(context);
        init();
    }

    public CallBackdropView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public CallBackdropView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        dimPaint.setColor(DIM_COLOR);
    }

    /** Rebuilds the blurred field for a new caller; null shows the plain dark background. */
    public void setPhoto(Bitmap photo) {
        Bitmap usable = (photo != null && !photo.isRecycled()) ? photo : null;
        if (usable == sourcePhoto) return;
        sourcePhoto = usable;
        Bitmap previous = field;
        field = usable == null ? null : buildField(usable);
        if (previous != null) previous.recycle();
        updateFieldSource();
        invalidate();
    }

    // ------------------------------------------------------------------ layout & drawing

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        float mid = w / 2f;
        bounds.set(0f, 0f, w, h);
        leftHalf.set(0f, 0f, mid, h);
        rightHalf.set(mid, 0f, w, h);
        declinePaint.setShader(new LinearGradient(0f, 0f, mid, 0f,
                DECLINE_TINT, DECLINE_CLEAR, Shader.TileMode.CLAMP));
        acceptPaint.setShader(new LinearGradient(w, 0f, mid, 0f,
                ACCEPT_TINT, ACCEPT_CLEAR, Shader.TileMode.CLAMP));
        updateFieldSource();
    }

    /** Centre-crops the square field to the view's aspect ratio. */
    private void updateFieldSource() {
        int w = getWidth();
        int h = getHeight();
        if (field == null || w <= 0 || h <= 0) return;
        int size = field.getWidth();
        if (w >= h) {
            int rows = Math.max(1, Math.round(size * h / (float) w));
            int top = (size - rows) / 2;
            fieldSource.set(0, top, size, top + rows);
        } else {
            int cols = Math.max(1, Math.round(size * w / (float) h));
            int left = (size - cols) / 2;
            fieldSource.set(left, 0, left + cols, size);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(BASE_COLOR);
        if (field != null && !fieldSource.isEmpty()) {
            canvas.drawBitmap(field, fieldSource, bounds, fieldPaint);
        }
        canvas.drawRect(bounds, dimPaint);
        if (declinePaint.getShader() != null) canvas.drawRect(leftHalf, declinePaint);
        if (acceptPaint.getShader() != null) canvas.drawRect(rightHalf, acceptPaint);
    }

    // ------------------------------------------------------------------ blur

    private static Bitmap buildField(Bitmap photo) {
        int[] pixels = samplePixels(photo);
        if (pixels == null) return null;
        int[] scratch = new int[pixels.length];
        for (int pass = 0; pass < BLUR_PASSES; pass++) {
            boxBlur(pixels, scratch, true);
            boxBlur(scratch, pixels, false);
        }
        try {
            return Bitmap.createBitmap(pixels, FIELD_SIZE, FIELD_SIZE, Bitmap.Config.ARGB_8888);
        } catch (RuntimeException e) {
            MainActivity.debug("HUD calls: cannot build the backdrop: " + e.getMessage());
            return null;
        }
    }

    /** Centre square of the photo, reduced to FIELD_SIZE x FIELD_SIZE pixels. */
    private static int[] samplePixels(Bitmap photo) {
        int side = Math.min(photo.getWidth(), photo.getHeight());
        if (side <= 0) return null;
        Bitmap square = null;
        Bitmap small = null;
        try {
            square = Bitmap.createBitmap(photo, (photo.getWidth() - side) / 2,
                    (photo.getHeight() - side) / 2, side, side);
            small = Bitmap.createScaledBitmap(square, FIELD_SIZE, FIELD_SIZE, true);
            int[] pixels = new int[FIELD_SIZE * FIELD_SIZE];
            small.getPixels(pixels, 0, FIELD_SIZE, 0, 0, FIELD_SIZE, FIELD_SIZE);
            return pixels;
        } catch (RuntimeException e) {
            MainActivity.debug("HUD calls: cannot sample the caller photo: " + e.getMessage());
            return null;
        } finally {
            if (small != null && small != square && small != photo) small.recycle();
            if (square != null && square != photo) square.recycle();
        }
    }

    /** One box-blur pass along rows or columns; the edges repeat the border pixel. */
    private static void boxBlur(int[] src, int[] dst, boolean horizontal) {
        int window = 2 * BLUR_RADIUS + 1;
        for (int y = 0; y < FIELD_SIZE; y++) {
            for (int x = 0; x < FIELD_SIZE; x++) {
                int red = 0;
                int green = 0;
                int blue = 0;
                for (int k = -BLUR_RADIUS; k <= BLUR_RADIUS; k++) {
                    int sx = horizontal ? clampIndex(x + k) : x;
                    int sy = horizontal ? y : clampIndex(y + k);
                    int color = src[sy * FIELD_SIZE + sx];
                    red += (color >> 16) & 0xFF;
                    green += (color >> 8) & 0xFF;
                    blue += color & 0xFF;
                }
                dst[y * FIELD_SIZE + x] = 0xFF000000 | ((red / window) << 16)
                        | ((green / window) << 8) | (blue / window);
            }
        }
    }

    private static int clampIndex(int i) {
        return Math.max(0, Math.min(FIELD_SIZE - 1, i));
    }
}
