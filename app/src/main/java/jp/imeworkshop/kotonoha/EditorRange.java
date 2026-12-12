package jp.imeworkshop.kotonoha;

/** An absolute UTF-16 replacement tied to an observed selection and surrounding text. */
record EditorRange(int start, int end, int selectionStart, int selectionEnd, String left, String text) {
    record Frame(String text, int offset, int selectionStart, int selectionEnd) {
        String slice(int start, int end) {
            long a = (long) start - offset, b = (long) end - offset;
            return offset >= 0 && a >= 0 && b >= a && b <= text.length() ? text.substring((int) a, (int) b) : null;
        }

        String before(int position, int characters) {
            if (offset < 0 || position < offset || position - offset > text.length()) return "";
            int start = Math.max(offset, position - characters);
            if (start < position && Character.isLowSurrogate(text.charAt(start - offset))) start++;
            return slice(start, position);
        }
    }

    boolean matches(Frame frame) {
        return frame != null
                && Math.min(frame.selectionStart(), frame.selectionEnd()) == Math.min(selectionStart, selectionEnd)
                && Math.max(frame.selectionStart(), frame.selectionEnd()) == Math.max(selectionStart, selectionEnd)
                && (left + text).equals(frame.slice(start - left.length(), end));
    }
}
