package vf.atmosphere;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * End Veil's two star tables as one list of numbers, read from the shader file that holds them
 * ({@code end_veil_tables.glsl}), so the picture the mod hands to the shader can never differ from the tables.
 *
 * <p>The list is laid out as a picture of {@link #WIDTH} pixels in a row: the tile entries first
 * ({@link #TILES} of them: six cube faces of 16 x 16 tiles), then the stars. One pixel holds one 32-bit entry, its
 * lowest eight bits in red, the next in green and blue, the highest in alpha. The shader reads a pixel back exactly
 * ({@code texelFetch}), so every star keeps its place, brightness and colour.
 *
 * <p>Nothing here needs the running game.
 */
public final class EndVeilStars {
    /** Pixels in a row. The shader has the same number ({@code index & 127}, {@code index >> 7}). */
    public static final int WIDTH = 128;
    /** Tile entries before the first star. The shader has the same number ({@code 1536 + index}). */
    public static final int TILES = 6 * 16 * 16;

    private static final Pattern TABLE = Pattern.compile(
        "const\\s+uvec4\\s+(EV_TILE|EV_STARS)\\s*\\[\\s*(\\d+)\\s*]\\s*=\\s*uvec4\\s*\\[\\s*\\d+\\s*]\\s*\\((.*?)\\)\\s*;", Pattern.DOTALL);
    private static final Pattern NUMBER = Pattern.compile("0x([0-9a-fA-F]{1,8})u");

    private EndVeilStars() {}

    /**
     * The tile entries followed by the star entries.
     *
     * @throws IllegalArgumentException when the file does not hold the two tables in the expected form
     */
    public static int[] parse(String shader) {
        int[] tiles = null, stars = null;
        Matcher table = TABLE.matcher(shader);
        while (table.find()) {
            int[] numbers = numbers(table.group(3), Integer.parseInt(table.group(2)) * 4, table.group(1));
            if (table.group(1).equals("EV_TILE")) tiles = numbers;
            else stars = numbers;
        }
        if (tiles == null || stars == null) throw new IllegalArgumentException("EV_TILE or EV_STARS not found");
        if (tiles.length != TILES) throw new IllegalArgumentException("EV_TILE has " + tiles.length + " entries, not " + TILES);
        for (int tile : tiles) {
            int first = tile & 0xffffff, count = tile >>> 24;
            if (first + count > stars.length) throw new IllegalArgumentException("A tile points past the last star");
        }
        int[] all = new int[tiles.length + stars.length];
        System.arraycopy(tiles, 0, all, 0, tiles.length);
        System.arraycopy(stars, 0, all, tiles.length, stars.length);
        return all;
    }

    private static int[] numbers(String text, int expected, String name) {
        int[] numbers = new int[expected];
        Matcher number = NUMBER.matcher(text);
        int count = 0;
        while (number.find()) {
            if (count == expected) throw new IllegalArgumentException(name + " has more than " + expected + " entries");
            numbers[count++] = Integer.parseUnsignedInt(number.group(1), 16);
        }
        if (count != expected) throw new IllegalArgumentException(name + " has " + count + " entries, not " + expected);
        return numbers;
    }

    /** Rows of the picture for this many entries. */
    public static int height(int entries) {
        return (entries + WIDTH - 1) / WIDTH;
    }
}
