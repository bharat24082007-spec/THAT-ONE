import { DatabaseSync } from 'node:sqlite';

export function openStore(path) {
    const db = new DatabaseSync(path);
    db.exec(`
        PRAGMA secure_delete = ON;
        PRAGMA journal_mode = DELETE;
        PRAGMA synchronous = EXTRA;
        PRAGMA foreign_keys = ON;
        CREATE TABLE IF NOT EXISTS shares (
            id TEXT PRIMARY KEY, owner TEXT NOT NULL, expires INTEGER NOT NULL,
            state TEXT NOT NULL, reference TEXT, width INTEGER, height INTEGER,
            digest TEXT, verifier TEXT, photo BLOB, point TEXT
        ) STRICT;
        CREATE INDEX IF NOT EXISTS share_owner ON shares(owner);
        CREATE TABLE IF NOT EXISTS sessions (
            share TEXT NOT NULL REFERENCES shares(id) ON DELETE CASCADE,
            secret TEXT PRIMARY KEY, csrf TEXT NOT NULL, expires INTEGER NOT NULL
        ) STRICT;
        CREATE INDEX IF NOT EXISTS session_share ON sessions(share);
        CREATE TABLE IF NOT EXISTS uploads (
            owner TEXT NOT NULL, deadline INTEGER NOT NULL, bytes INTEGER NOT NULL
        ) STRICT;
    `);
    const statements = new Map();
    function sql(query) {
        if (!statements.has(query)) statements.set(query, db.prepare(query));
        return statements.get(query);
    }
    function transaction(operation) {
        db.exec('BEGIN IMMEDIATE');
        try {
            const result = operation();
            db.exec('COMMIT');
            return result;
        } catch (error) {
            db.exec('ROLLBACK');
            throw error;
        }
    }
    const clear = (id, state) => {
        sql('DELETE FROM sessions WHERE share = ?').run(id);
        sql(`UPDATE shares SET state = ?, reference = NULL, width = NULL, height = NULL,
             digest = NULL, verifier = NULL, photo = NULL, point = NULL WHERE id = ?`).run(state, id);
    };
    const purge = now => transaction(() => {
        for (const { id } of sql("SELECT id FROM shares WHERE expires <= ? AND state = 'live'").all(now)) {
            clear(id, 'expired');
        }
        sql('DELETE FROM shares WHERE expires <= ?').run(now - 600_000);
        sql('DELETE FROM sessions WHERE expires <= ?').run(now);
        sql('DELETE FROM uploads WHERE deadline <= ?').run(now);
    });
    return { sql, transaction, clear, purge, close: () => db.close() };
}
