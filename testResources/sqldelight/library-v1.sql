CREATE TABLE albums (
  collection_id INTEGER NOT NULL PRIMARY KEY,
  title TEXT NOT NULL,
  artist TEXT NOT NULL,
  release_year INTEGER,
  artwork_url TEXT,
  saved_at_ms INTEGER NOT NULL
);

CREATE TABLE tracks (
  album_id INTEGER NOT NULL REFERENCES albums(collection_id) ON DELETE CASCADE,
  track_id INTEGER NOT NULL,
  title TEXT NOT NULL,
  disc_number INTEGER,
  track_number INTEGER,
  duration_ms INTEGER,
  PRIMARY KEY (album_id, track_id)
);

CREATE TABLE album_artwork (
  album_id INTEGER NOT NULL PRIMARY KEY REFERENCES albums(collection_id) ON DELETE CASCADE,
  image_bytes BLOB NOT NULL
);

INSERT INTO albums VALUES (42, 'Original album', 'Artist', 2004, NULL, 100);
INSERT INTO tracks VALUES (42, 2, 'Second track', 1, 2, NULL);
INSERT INTO tracks VALUES (42, 1, 'First track', 1, 1, 1000);
INSERT INTO album_artwork VALUES (42, X'0102');
