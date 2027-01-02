package com.scriptcraft.client;

/** Quarter-turns in sprite space. Rotate about the whole texture, not each narrow quad of a wedge. */
final class TextureRotation {
    private TextureRotation() {}

    static void rotate(int[] vertices, int turns, float u0, float u1, float v0, float v1) {
        float width = u1 - u0, height = v1 - v0;
        if (width <= 0 || height <= 0 || (turns & 3) == 0) return;
        int stride = vertices.length / 4;
        for (int i = 0; i < 4; i++) {
            int uv = i * stride + 4;
            float u = Math.max(0f, Math.min(1f, (Float.intBitsToFloat(vertices[uv]) - u0) / width));
            float v = Math.max(0f, Math.min(1f, (Float.intBitsToFloat(vertices[uv + 1]) - v0) / height));
            // Read the source with the inverse rotation. The texture V axis points down.
            float x, y;
            switch (turns & 3) {
                case 1 -> { x = v; y = 1f - u; }
                case 2 -> { x = 1f - u; y = 1f - v; }
                default -> { x = 1f - v; y = u; }
            }
            vertices[uv] = Float.floatToRawIntBits(u0 + x * width);
            vertices[uv + 1] = Float.floatToRawIntBits(v0 + y * height);
        }
    }
}
