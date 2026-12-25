package docvault.service.web;

/** Which part of a list a request asks for. Only Paging makes it from a request. */
public record PageParams(int offset, int limit) {}
