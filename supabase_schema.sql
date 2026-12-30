-- ========================================================
-- RMusic (RM) — Supabase Database Setup Script
-- Run this in the Supabase Dashboard -> SQL Editor -> Run
-- ========================================================

-- 1. Enable UUID Extension if not enabled
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- 2. Create Playlists Table (composite PK prevents cross-user collisions)
CREATE TABLE IF NOT EXISTS public.playlists (
    id TEXT NOT NULL,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    title TEXT NOT NULL,
    subtitle TEXT DEFAULT '',
    thumbnail TEXT,
    tracks_json TEXT DEFAULT '[]',
    updated_at BIGINT DEFAULT (EXTRACT(EPOCH FROM NOW()) * 1000)::BIGINT,
    PRIMARY KEY (user_id, id)
);

-- 3. Create Liked Songs Table
CREATE TABLE IF NOT EXISTS public.liked_tracks (
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    track_id TEXT NOT NULL,
    title TEXT DEFAULT '',
    artist TEXT DEFAULT '',
    thumbnail TEXT,
    duration_seconds INT DEFAULT 0,
    added_at BIGINT NOT NULL,
    PRIMARY KEY (user_id, track_id)
);

-- 4. Create Favorite Artists Table
CREATE TABLE IF NOT EXISTS public.fav_artists (
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    artist_id TEXT NOT NULL,
    name TEXT NOT NULL,
    thumbnail TEXT,
    added_at BIGINT NOT NULL,
    PRIMARY KEY (user_id, artist_id)
);

-- 5. Enable Row Level Security (RLS)
ALTER TABLE public.playlists ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.liked_tracks ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.fav_artists ENABLE ROW LEVEL SECURITY;

-- 6. RLS Policies for Playlists
DROP POLICY IF EXISTS "Users can manage their own playlists" ON public.playlists;
CREATE POLICY "Users can manage their own playlists"
    ON public.playlists
    FOR ALL
    USING (auth.uid() = user_id)
    WITH CHECK (auth.uid() = user_id);

-- 7. RLS Policies for Liked Tracks
DROP POLICY IF EXISTS "Users can manage their liked tracks" ON public.liked_tracks;
CREATE POLICY "Users can manage their liked tracks"
    ON public.liked_tracks
    FOR ALL
    USING (auth.uid() = user_id)
    WITH CHECK (auth.uid() = user_id);

-- 8. RLS Policies for Favorite Artists
DROP POLICY IF EXISTS "Users can manage their favorite artists" ON public.fav_artists;
CREATE POLICY "Users can manage their favorite artists"
    ON public.fav_artists
    FOR ALL
    USING (auth.uid() = user_id)
    WITH CHECK (auth.uid() = user_id);

-- 9. Grants scoped to authenticated users only (no blanket anon write access)
REVOKE ALL ON TABLE public.playlists FROM anon;
REVOKE ALL ON TABLE public.liked_tracks FROM anon;
REVOKE ALL ON TABLE public.fav_artists FROM anon;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.playlists TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.liked_tracks TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.fav_artists TO authenticated;

-- 10. Instant Phone <-> Desktop Playback Handoff Table
CREATE TABLE IF NOT EXISTS public.playback_handoff (
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    device_id TEXT NOT NULL,
    device_name TEXT DEFAULT '',
    platform TEXT NOT NULL DEFAULT 'android',
    track_id TEXT NOT NULL,
    title TEXT NOT NULL DEFAULT '',
    artists TEXT DEFAULT '',
    thumbnail TEXT,
    duration_seconds INT,
    position_ms BIGINT NOT NULL DEFAULT 0,
    is_playing BOOLEAN NOT NULL DEFAULT TRUE,
    queue_json TEXT NOT NULL DEFAULT '[]',
    updated_at BIGINT NOT NULL DEFAULT (EXTRACT(EPOCH FROM NOW()) * 1000)::BIGINT,
    PRIMARY KEY (user_id, device_id)
);

ALTER TABLE public.playback_handoff ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Users can manage their own playback handoff" ON public.playback_handoff;
CREATE POLICY "Users can manage their own playback handoff"
    ON public.playback_handoff
    FOR ALL
    USING (auth.uid() = user_id)
    WITH CHECK (auth.uid() = user_id);

REVOKE ALL ON TABLE public.playback_handoff FROM anon;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.playback_handoff TO authenticated;

-- 11. Collaborative Shared Playlists Table
CREATE TABLE IF NOT EXISTS public.collab_playlists (
    playlist_id TEXT NOT NULL,
    member_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    owner_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    invite_code TEXT NOT NULL,
    title TEXT NOT NULL DEFAULT '',
    role TEXT NOT NULL DEFAULT 'editor',
    joined_at BIGINT NOT NULL DEFAULT (EXTRACT(EPOCH FROM NOW()) * 1000)::BIGINT,
    updated_at BIGINT NOT NULL DEFAULT (EXTRACT(EPOCH FROM NOW()) * 1000)::BIGINT,
    PRIMARY KEY (playlist_id, member_id)
);

CREATE INDEX IF NOT EXISTS idx_collab_playlists_invite_code
    ON public.collab_playlists (invite_code);

ALTER TABLE public.collab_playlists ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Authenticated users can read collab playlists" ON public.collab_playlists;
CREATE POLICY "Authenticated users can read collab playlists"
    ON public.collab_playlists
    FOR SELECT
    TO authenticated
    USING (true);

DROP POLICY IF EXISTS "Users can join or update their own collab membership" ON public.collab_playlists;
CREATE POLICY "Users can join or update their own collab membership"
    ON public.collab_playlists
    FOR INSERT
    TO authenticated
    WITH CHECK (auth.uid() = member_id);

DROP POLICY IF EXISTS "Users can update their own collab membership" ON public.collab_playlists;
CREATE POLICY "Users can update their own collab membership"
    ON public.collab_playlists
    FOR UPDATE
    TO authenticated
    USING (auth.uid() = member_id OR auth.uid() = owner_id)
    WITH CHECK (auth.uid() = member_id OR auth.uid() = owner_id);

DROP POLICY IF EXISTS "Users can leave or owners can remove collab members" ON public.collab_playlists;
CREATE POLICY "Users can leave or owners can remove collab members"
    ON public.collab_playlists
    FOR DELETE
    TO authenticated
    USING (auth.uid() = member_id OR auth.uid() = owner_id);

REVOKE ALL ON TABLE public.collab_playlists FROM anon;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.collab_playlists TO authenticated;
