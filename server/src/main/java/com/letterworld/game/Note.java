package com.letterworld.game;

/** A note pinned to the wall. Stored in Redis as JSON and sent to clients as-is. */
public record Note(long id, double x, double y, String text, String author, long createdAt) {
}
