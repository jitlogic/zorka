package org.mariadb.r2dbc.client;

/** Fake of what the decoder expects. */
public enum DecoderState {
    INIT_HANDSHAKE, QUERY_RESPONSE, PREPARE_RESPONSE
}
