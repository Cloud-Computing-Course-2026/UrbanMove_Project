CREATE TABLE IF NOT EXISTS user_profiles (
    user_id UUID PRIMARY KEY, display_name VARCHAR(200), contact_data TEXT);
CREATE TABLE IF NOT EXISTS user_history_events (
    event_id UUID PRIMARY KEY, user_id UUID NOT NULL, event_type VARCHAR(100) NOT NULL,
    payload TEXT NOT NULL, occurred_at TIMESTAMP WITH TIME ZONE NOT NULL);
