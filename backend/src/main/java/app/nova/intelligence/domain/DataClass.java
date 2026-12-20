package app.nova.intelligence.domain;

/** How sensitive a request is. PERSONAL requests are only ever processed by the local model. */
public enum DataClass { GENERAL, PERSONAL }
