package lu.fisch.canze.widgets;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;

/**
 * Round caller avatar for the HUD call card: the photo, centre-cropped into a circle with a
 * thin light ring, or the caller's initials on a colour derived from them. The circle is
 * centred and fits the view, capped so it never dominates a tall band.
 */
public class CallAvatarView extends View {

    private static final float RING_DP = 2f;
    private static final float MAX_DIAMETER_DP = 140f;
    private static final float INITIALS_SCALE = 0.8f;
    private static final int RING_COLOR = 0x99FFFFFF;
    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final String UNKNOWN_INITIALS = "?";
    private static final int[] PALETTE = {
            0xFF5C6BC0, 0xFF26A69A, 0xFFAB47BC, 0xFFEF6C00, 0xFF42A5F5, 0xFF8D6E63
    };

    private final Paint photoPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix shaderMatrix = new Matrix();

    private Bitmap photo;
    private String initials = UNKNOWN_INITIALS;
    private float density = 1f;
    private float centerX;
    private float centerY;
    private float radius;

    public CallAvatarView(Context context) {
        super(context);
        init();
    }

    public CallAvatarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public CallAvatarView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        density = getResources().getDisplayMetrics().density;
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(RING_DP * density);
        ringPaint.setColor(RING_COLOR);
        textPaint.setColor(TEXT_COLOR);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        fillPaint.setColor(colorFor(initials));
    }

    /** The photo when there is one, otherwise the initials ("?" when null or empty). */
    public void setCaller(Bitmap newPhoto, String newInitials) {
        Bitmap usable = (newPhoto != null && !newPhoto.isRecycled()) ? newPhoto : null;
        String text = TextUtils.isEmpty(newInitials) ? UNKNOWN_INITIALS : newInitials;
        if (usable == photo && text.equals(initials)) return;
        photo = usable;
        initials = text;
        fillPaint.setColor(colorFor(text));
        updateShader();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float ring = ringPaint.getStrokeWidth();
        float maxRadius = MAX_DIAMETER_DP * density / 2f;
        radius = Math.max(0f, Math.min(Math.min(w, h) / 2f - ring, maxRadius));
        centerX = w / 2f;
        centerY = h / 2f;
        textPaint.setTextSize(Math.max(1f, radius * INITIALS_SCALE));
        updateShader();
    }

    /** Scales the photo so its shorter side fills the circle, centred. */
    private void updateShader() {
        if (photo == null || radius <= 0f) {
            photoPaint.setShader(null);
            return;
        }
        int side = Math.min(photo.getWidth(), photo.getHeight());
        if (side <= 0) {
            photoPaint.setShader(null);
            return;
        }
        float scale = radius * 2f / side;
        shaderMatrix.setScale(scale, scale);
        shaderMatrix.postTranslate(centerX - photo.getWidth() * scale / 2f,
                centerY - photo.getHeight() * scale / 2f);
        BitmapShader shader = new BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        shader.setLocalMatrix(shaderMatrix);
        photoPaint.setShader(shader);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (radius <= 0f) return;
        if (photoPaint.getShader() != null) {
            canvas.drawCircle(centerX, centerY, radius, photoPaint);
        } else {
            canvas.drawCircle(centerX, centerY, radius, fillPaint);
            float baseline = centerY - (textPaint.descent() + textPaint.ascent()) / 2f;
            canvas.drawText(initials, centerX, baseline, textPaint);
        }
        canvas.drawCircle(centerX, centerY, radius, ringPaint);
    }

    private static int colorFor(String text) {
        return PALETTE[(text.hashCode() & 0x7FFFFFFF) % PALETTE.length];
    }
}
