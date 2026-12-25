package docvault.gateway;

import docvault.gateway.AiRequest.ToolChoice;

/** The five tools (docs/spec/06, section 8). On the wire, the names are in small letters. */
enum AiTool implements ToolChoice {
    LIST_DOCUMENTS,
    READ_DOCUMENT,
    SEARCH_CORPUS,
    CALCULATE,
    PROPOSE
}
