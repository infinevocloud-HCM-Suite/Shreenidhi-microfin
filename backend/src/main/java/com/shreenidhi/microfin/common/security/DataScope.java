package com.shreenidhi.microfin.common.security;

/** Row-visibility scope granted to a role permission. */
public enum DataScope {
    OWN("O", 1),
    BRANCH("B", 2),
    ALL("A", 3);

    private final String letter;
    private final int rank;

    DataScope(String letter, int rank) {
        this.letter = letter;
        this.rank = rank;
    }

    public String letter() {
        return letter;
    }

    public static DataScope widest(DataScope a, DataScope b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.rank >= b.rank ? a : b;
    }

    public static DataScope fromLetter(String letter) {
        if (letter != null) {
            for (DataScope scope : values()) {
                if (scope.letter.equals(letter)) {
                    return scope;
                }
            }
        }
        throw new IllegalArgumentException("Unknown data scope letter: " + letter);
    }
}

