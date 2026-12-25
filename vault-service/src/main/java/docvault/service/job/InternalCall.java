package docvault.service.job;

import io.vertx.ext.web.RoutingContext;

/** One request to a route of the internal port. */
record InternalCall(InternalRoute route, RoutingContext context, BodyStream body) {}
