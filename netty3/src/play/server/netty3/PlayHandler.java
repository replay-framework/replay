package play.server.netty3;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Collections.unmodifiableList;
import static java.util.Objects.requireNonNullElse;
import static org.jboss.netty.handler.codec.http.HttpHeaders.Names.CACHE_CONTROL;
import static org.jboss.netty.handler.codec.http.HttpHeaders.Names.CONNECTION;
import static org.jboss.netty.handler.codec.http.HttpHeaders.Names.CONTENT_LENGTH;
import static org.jboss.netty.handler.codec.http.HttpHeaders.Names.CONTENT_TYPE;
import static org.jboss.netty.handler.codec.http.HttpHeaders.Names.COOKIE;
import static org.jboss.netty.handler.codec.http.HttpHeaders.Names.DATE;
import static org.jboss.netty.handler.codec.http.HttpHeaders.Names.ETAG;
import static org.jboss.netty.handler.codec.http.HttpHeaders.Names.EXPIRES;
import static org.jboss.netty.handler.codec.http.HttpHeaders.Names.HOST;
import static org.jboss.netty.handler.codec.http.HttpHeaders.Names.IF_MODIFIED_SINCE;
import static org.jboss.netty.handler.codec.http.HttpHeaders.Names.IF_NONE_MATCH;
import static org.jboss.netty.handler.codec.http.HttpHeaders.Names.LAST_MODIFIED;
import static org.jboss.netty.handler.codec.http.HttpHeaders.Names.SET_COOKIE;
import static play.server.ServerHelper.findFile;
import static play.server.ServerHelper.maxContentLength;
import static play.utils.Utils.formatMemorySize;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import com.google.errorprone.annotations.CheckReturnValue;
import org.jspecify.annotations.NullMarked;
import org.apache.commons.io.IOUtils;
import org.jboss.netty.buffer.ChannelBuffer;
import org.jboss.netty.buffer.ChannelBufferInputStream;
import org.jboss.netty.buffer.ChannelBuffers;
import org.jboss.netty.channel.Channel;
import org.jboss.netty.channel.ChannelFuture;
import org.jboss.netty.channel.ChannelFutureListener;
import org.jboss.netty.channel.ChannelHandler;
import org.jboss.netty.channel.ChannelHandlerContext;
import org.jboss.netty.channel.ExceptionEvent;
import org.jboss.netty.channel.MessageEvent;
import org.jboss.netty.channel.SimpleChannelUpstreamHandler;
import org.jboss.netty.handler.codec.frame.TooLongFrameException;
import org.jboss.netty.handler.codec.http.DefaultHttpResponse;
import org.jboss.netty.handler.codec.http.HttpHeaders;
import org.jboss.netty.handler.codec.http.HttpMessage;
import org.jboss.netty.handler.codec.http.HttpMethod;
import org.jboss.netty.handler.codec.http.HttpRequest;
import org.jboss.netty.handler.codec.http.HttpResponse;
import org.jboss.netty.handler.codec.http.HttpResponseStatus;
import org.jboss.netty.handler.codec.http.HttpVersion;
import org.jboss.netty.handler.codec.http.cookie.Cookie;
import org.jboss.netty.handler.codec.http.cookie.DefaultCookie;
import org.jboss.netty.handler.codec.http.cookie.ServerCookieDecoder;
import org.jboss.netty.handler.codec.http.cookie.ServerCookieEncoder;
import org.jboss.netty.handler.stream.ChunkedInput;
import org.jboss.netty.handler.stream.ChunkedStream;
import org.jboss.netty.handler.stream.ChunkedWriteHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import play.Invocation;
import play.InvocationContext;
import play.Invoker;
import play.Play;
import play.data.binding.CachedBoundActionMethodArgs;
import play.db.jpa.JPA;
import play.exceptions.UnexpectedException;
import play.i18n.Messages;
import play.libs.MimeTypes;
import play.mvc.ActionInvoker;
import play.mvc.Http;
import play.mvc.Http.Request;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.mvc.Scope;
import play.mvc.Scope.RenderArgs;
import play.mvc.results.NotFound;
import play.mvc.results.RenderStatic;
import play.server.IpParser;
import play.server.ServerAddress;
import play.server.ServerHelper;
import play.utils.ErrorsCookieCrypter;
import play.utils.Utils;

@NullMarked
@CheckReturnValue
public class PlayHandler extends SimpleChannelUpstreamHandler {
  private static final Logger logger = LoggerFactory.getLogger(PlayHandler.class);
  private static final Logger securityLogger = LoggerFactory.getLogger("security");
  private final IpParser ipParser = new IpParser();
  private final ServerHelper serverHelper = new ServerHelper();
  private final FileService fileService = new FileService();
  private final ErrorsCookieCrypter errorsCookieCrypter = new ErrorsCookieCrypter();
  private final Map<String, RenderStatic> staticPathsCache = new HashMap<>();
  private final int maxContentLength = maxContentLength(-1);

  /** The Pipeline is given for a PlayHandler */
  final Map<String, ChannelHandler> pipelines = new HashMap<>();

  private final Invoker invoker;
  private final ActionInvoker actionInvoker;

  PlayHandler(Invoker invoker, ActionInvoker actionInvoker) {
    this.invoker = invoker;
    this.actionInvoker = actionInvoker;
  }

  @Override
  public void messageReceived(final ChannelHandlerContext ctx, MessageEvent messageEvent) {
    Object msg = messageEvent.getMessage();

    // Http request
    if (msg instanceof HttpRequest nettyRequest) {
      logger.trace("messageReceived: begin :{}:{}", nettyRequest.getMethod(), nettyRequest.getUri());

      Request request = new Request();
      Response response = new Response();

      // Plain old HttpRequest
      try {
        Http.Request.setCurrent(request);
        Http.Response.setCurrent(response);

        request = parseRequest(nettyRequest, messageEvent);
        Http.Request.setCurrent(request);

        // Buffered in memory output
        response.out = new ByteArrayOutputStream();

        // Direct output (will be set later)
        response.direct = null;

        // Streamed output (using response.writeChunk)
        final Request r = request;
        response.onWriteChunk(result -> writeChunk(r, response, ctx, nettyRequest, result));

        // Raw invocation
        boolean raw =
            Play.pluginCollection.rawInvocation(
                request, response, null, RenderArgs.current(), null);
        if (raw) {
          copyResponse(ctx, request, response, nettyRequest);
        } else {
          // Delegate to Play framework
          invoker.invoke(new Netty3Invocation(request, response, ctx, nettyRequest, messageEvent));
        }

      } catch (URISyntaxException ex) {
        // Do not log the stack trace for URI parsing errors. An info line suffices.
        logger.info("{} - {} :{}:{}", ex.getClass().getSimpleName(), ex.getMessage(), nettyRequest.getMethod(), nettyRequest.getUri());
        serve400(ex, ctx, request);
      } catch (IllegalArgumentException ex) {
        logger.warn("Exception on request. serving 400 back :{}:{}", nettyRequest.getMethod(), nettyRequest.getUri(), ex);
        serve400(ex, ctx, request);
      } catch (Exception ex) {
        logger.warn("Exception on request. serving 500 back :{}:{}", nettyRequest.getMethod(), nettyRequest.getUri(), ex);
        serve500(ex, ctx, request, response);
      }
      logger.trace("messageReceived: end :{}:{}", nettyRequest.getMethod(), nettyRequest.getUri());
    }
    else {
      logger.trace("messageReceived: unsupported message type {} {}", msg.getClass().getName(), msg);
    }
  }

  private class Netty3Invocation extends Invocation {
    private final ChannelHandlerContext ctx;
    private final Request request;
    private final Response response;
    private final HttpRequest nettyRequest;
    private final MessageEvent event;

    private Netty3Invocation(
        Request request,
        Response response,
        ChannelHandlerContext ctx,
        HttpRequest nettyRequest,
        MessageEvent e) {
      this.ctx = ctx;
      this.request = request;
      this.response = response;
      this.nettyRequest = nettyRequest;
      this.event = e;
    }

    @Override
    public boolean init() throws IOException {
      logger.trace("init: begin :{}:{}", request.method, request.path);

      Request.setCurrent(request);
      Response.setCurrent(response);
      RenderArgs.current.set(null);
      CachedBoundActionMethodArgs.init();

      try {
        if (Play.mode == Play.Mode.DEV) {
          Router.detectChanges();
        }
        if (Play.mode == Play.Mode.PROD
            && staticPathsCache.containsKey(
                request.domain + " " + request.method + " " + request.path)) {
          RenderStatic rs;
          synchronized (staticPathsCache) {
            rs = staticPathsCache.get(request.domain + " " + request.method + " " + request.path);
          }
          serveStatic(rs, ctx, request, response, nettyRequest, event);
          logger.trace("init: end false :{}:{}", request.method, request.path);
          return false;
        }
        Router.instance.routeOnlyStatic(request);
        super.init();
      } catch (NotFound nf) {
        serve404(nf, ctx, request);
        logger.trace("init: end false :{}:{}", request.method, request.path);
        return false;
      } catch (RenderStatic rs) {
        if (Play.mode == Play.Mode.PROD) {
          synchronized (staticPathsCache) {
            staticPathsCache.put(request.domain + " " + request.method + " " + request.path, rs);
          }
        }
        serveStatic(rs, ctx, request, response, nettyRequest, this.event);
        logger.trace("init: end false :{}:{}", request.method, request.path);
        return false;
      }

      logger.trace("init: end true :{}:{}", request.method, request.path);
      return true;
    }

    @Override
    public InvocationContext getInvocationContext() {
      ActionInvoker.resolve(request);
      return new InvocationContext(
          Http.invocationType,
          request.invokedMethod.getAnnotations(),
          request.invokedMethod.getDeclaringClass().getAnnotations());
    }

    @Override
    public void run() {
      try {
        logger.trace("run: begin :{}:{}", request.method, request.path);
        try {
          preInit();
          if (init()) {
            before();
            JPA.withinFilter(
                () -> {
                  execute();
                  return null;
                });
            after();
            onSuccess();
          }
        } catch (Throwable e) {
          onActionInvocationException(request, response, e);
        } finally {
          Play.pluginCollection.onActionInvocationFinally(request, response);
          InvocationContext.current.remove();
        }
      } catch (Exception e) {
        serve500(e, ctx, request, response);
      }
      logger.trace("run: end :{}:{}", request.method, request.path);
    }

    @Override
    public void execute() {
      if (!ctx.getChannel().isConnected()) {
        try {
          ctx.getChannel().close();
        } catch (Throwable e) {
          // Ignore
        }
        return;
      }

      // Check if the size was exceeded before re-rendering, so we can render the error
      saveExceededSizeError(nettyRequest, request);
      actionInvoker.invoke(request, response);
    }

    @Override
    public void onSuccess() throws Exception {
      super.onSuccess();
      if (response.chunked) {
        closeChunked(response);
      } else {
        copyResponse(ctx, request, response, nettyRequest);
      }
      logger.trace("execute: end :{}:{}", request.method, request.path);
    }
  }

  private void saveExceededSizeError(HttpRequest nettyRequest, Request request) {
    String warning = nettyRequest.headers().get(HttpHeaders.Names.WARNING);
    String length = nettyRequest.headers().get(HttpHeaders.Names.CONTENT_LENGTH);
    if (warning != null) {
      logger.trace("saveExceededSizeError: begin :{}:{}", request.method, request.path);

      try {
        StringBuilder error = new StringBuilder();
        error.append("\u0000");
        // Cannot put warning which is
        // play.netty.content.length.exceeded
        // as Key as it will result error when printing error
        error.append("play.netty.maxContentLength");
        error.append(":");
        String size;
        try {
          size = formatMemorySize(Long.parseLong(length));
        } catch (Exception e) {
          size = length + " bytes";
        }
        error.append(Messages.get(warning, size));
        error.append("\u0001");
        error.append(size);
        error.append("\u0000");
        Http.Cookie cookieErrors = request.cookies.get(Scope.COOKIE_PREFIX + "_ERRORS");
        if (cookieErrors != null && cookieErrors.value != null && !cookieErrors.value.isEmpty()) {
          try {
            String decryptErrors =
                errorsCookieCrypter.decrypt(URLDecoder.decode(cookieErrors.value, UTF_8));
            error.append(decryptErrors);
          } catch (RuntimeException e) {
            securityLogger.error(
                "Failed to decrypt cookie {}: {}",
                Scope.COOKIE_PREFIX + "_ERRORS",
                cookieErrors.value,
                e);
          }
        }
        String errorData = URLEncoder.encode(errorsCookieCrypter.encrypt(error.toString()), UTF_8);
        Http.Cookie cookie = new Http.Cookie(Scope.COOKIE_PREFIX + "_ERRORS", errorData);
        request.cookies.put(Scope.COOKIE_PREFIX + "_ERRORS", cookie);
        logger.trace("saveExceededSizeError: end :{}:{}", request.method, request.path);
      } catch (RuntimeException e) {
        throw new UnexpectedException("Serialization problem for %s %s".formatted(request.method, request.path), e);
      }
    }
  }

  private void addToResponse(Response response, HttpResponse nettyResponse) {
    addContentTypeToResponse(nettyResponse, response);
    addHeadersToResponse(nettyResponse, response.headers);
    addDateToResponse(nettyResponse);
    addCookiesToResponse(nettyResponse, response.cookies);
    addCacheControlToResponse(nettyResponse, response);
  }

  private void addContentTypeToResponse(HttpResponse nettyResponse, Response response) {
    String contentType = serverHelper.getContentTypeValue(response);
    nettyResponse.headers().set(CONTENT_TYPE, contentType);
  }

  private void addHeadersToResponse(HttpResponse nettyResponse, Map<String, Http.Header> headers) {
    for (Map.Entry<String, Http.Header> entry : headers.entrySet()) {
      Http.Header hd = entry.getValue();
      for (String value : hd.values) {
        nettyResponse.headers().add(entry.getKey(), value);
      }
    }
  }

  private void addDateToResponse(HttpResponse nettyResponse) {
    nettyResponse.headers().set(DATE, Utils.getHttpDateFormatter().format(new Date()));
  }

  private void addCookiesToResponse(HttpResponse nettyResponse, Map<String, Http.Cookie> cookies) {
    for (Http.Cookie cookie : cookies.values()) {
      Cookie c = new DefaultCookie(cookie.name, cookie.value);
      c.setSecure(cookie.secure);
      c.setPath(cookie.path);
      if (cookie.domain != null) {
        c.setDomain(cookie.domain);
      }
      if (cookie.maxAge != null) {
        c.setMaxAge(cookie.maxAge);
      }
      c.setHttpOnly(cookie.httpOnly);
      String encodedCookie = ServerCookieEncoder.STRICT.encode(c);
      if (cookie.sameSite != null) {
        // Netty 3 doesn't support the "SameSite" attribute
        encodedCookie += "; SameSite=" + cookie.sameSite.value;
      }
      nettyResponse.headers().add(SET_COOKIE, encodedCookie);
    }
  }

  private void addCacheControlToResponse(HttpResponse nettyResponse, Response response) {
    if (!response.headers.containsKey(CACHE_CONTROL)
        && !response.headers.containsKey(EXPIRES)
        && !(response.direct instanceof File)) {
      nettyResponse.headers().set(CACHE_CONTROL, "no-cache");
    }
  }

  private void writeResponse(
      ChannelHandlerContext ctx,
      Response response,
      HttpResponse nettyResponse,
      HttpRequest nettyRequest) {
    logger.trace("writeResponse: begin :{}:{}", nettyRequest.getMethod(), nettyRequest.getUri());

    boolean keepAlive = isKeepAlive(nettyRequest);
    byte[] content =
        nettyRequest.getMethod().equals(HttpMethod.HEAD) ? new byte[0] : response.out.toByteArray();

    ChannelBuffer buf = ChannelBuffers.copiedBuffer(content);
    nettyResponse.setContent(buf);

    if (!nettyResponse.getStatus().equals(HttpResponseStatus.NOT_MODIFIED)) {
      logger.trace("writeResponse: content length [{}] for :{}:{}",
          response.out.size(), nettyRequest.getMethod(), nettyRequest.getUri());
      setContentLength(nettyResponse, response.out.size());
    }

    ChannelFuture f = null;
    if (ctx.getChannel().isOpen()) {
      f = ctx.getChannel().write(nettyResponse);
    } else {
      logger.debug(
          "Try to write on a closed channel[keepAlive:{}]: Remote host may have closed the connection :{}:{}",
          keepAlive, nettyRequest.getMethod(), nettyRequest.getUri());
    }

    // Decide whether to close the connection or not.
    if (f != null && !keepAlive) {
      // Close the connection when the whole content is written out.
      f.addListener(ChannelFutureListener.CLOSE);
    }
    logger.trace("writeResponse: end :{}:{}", nettyRequest.getMethod(), nettyRequest.getUri());
  }

  private void copyResponse(
      ChannelHandlerContext ctx, Request request, Response response, HttpRequest nettyRequest)
      throws Exception {
    logger.trace("copyResponse: begin :{}:{}", request.method, request.path);

    // Decide whether to close the connection or not.

    HttpResponse nettyResponse = createHttpResponse(HttpResponseStatus.valueOf(response.status));

    addToResponse(response, nettyResponse);

    File file = response.direct instanceof File ? (File) response.direct : null;
    InputStream is = response.direct instanceof InputStream ? (InputStream) response.direct : null;
    ChunkedInput stream =
        response.direct instanceof ChunkedInput ? (ChunkedInput) response.direct : null;

    boolean keepAlive = isKeepAlive(nettyRequest);
    if (file != null && file.isFile()) {
      addETag(nettyRequest, nettyResponse, file);
      if (nettyResponse.getStatus().equals(HttpResponseStatus.NOT_MODIFIED)) {

        Channel ch = ctx.getChannel();

        // Write the initial line and the header.
        ChannelFuture writeFuture = ch.write(nettyResponse);

        if (!keepAlive) {
          // Close the connection when the whole content is
          // written out.
          writeFuture.addListener(ChannelFutureListener.CLOSE);
        }
      } else {
        fileService.serve(
            file, nettyRequest, nettyResponse, ctx, request, response, ctx.getChannel());
      }
    } else if (is != null) {
      boolean hasBody =
          !nettyRequest.getMethod().equals(HttpMethod.HEAD)
              && !nettyResponse.getStatus().equals(HttpResponseStatus.NOT_MODIFIED);
      if (hasBody && !nettyResponse.headers().contains(CONTENT_LENGTH)) {
        // The length is unknown: the end of the body is marked by closing the connection.
        keepAlive = false;
        nettyResponse.headers().set(CONNECTION, "close");
      }
      ChannelFuture writeFuture = ctx.getChannel().write(nettyResponse);
      if (hasBody) {
        writeFuture = ctx.getChannel().write(new ChunkedStream(is));
      } else {
        is.close();
      }
      if (!keepAlive) {
        writeFuture.addListener(ChannelFutureListener.CLOSE);
      }
    } else if (stream != null) {
      ChannelFuture writeFuture = ctx.getChannel().write(nettyResponse);
      if (!nettyRequest.getMethod().equals(HttpMethod.HEAD)
          && !nettyResponse.getStatus().equals(HttpResponseStatus.NOT_MODIFIED)) {
        writeFuture = ctx.getChannel().write(stream);
      } else {
        stream.close();
      }
      if (!keepAlive) {
        writeFuture.addListener(ChannelFutureListener.CLOSE);
      }
    } else {
      writeResponse(ctx, response, nettyResponse, nettyRequest);
    }
    logger.trace("copyResponse: end :{}:{}", request.method, request.path);
  }

  private String getRemoteIPAddress(MessageEvent e) {
    return ipParser.getRemoteIpAddress((InetSocketAddress) e.getRemoteAddress());
  }

  Request parseRequest(HttpRequest nettyRequest, MessageEvent messageEvent)
      throws IOException, URISyntaxException {
    logger.trace("parseRequest: begin :{}:{}", nettyRequest.getMethod(), nettyRequest.getUri());

    String contentType = nettyRequest.headers().get(CONTENT_TYPE);

    // May throw URISyntaxException when URI parsing errors, resulting in a 400 response.
    URI uri = new URI(nettyRequest.getUri());

    String relativeUrl = serverHelper.relativeUrl(uri.getRawPath(), uri.getRawQuery());
    String host = nettyRequest.headers().get(HOST);
    boolean isLoopback =
        ipParser.isLoopback(host, (InetSocketAddress) messageEvent.getRemoteAddress());
    ServerAddress serverAddress = ipParser.parseHost(host);
    InputStream body = readBody(nettyRequest);

    Request request =
        Request.createRequest(
            getRemoteIPAddress(messageEvent),
            nettyRequest.getMethod().getName(),
            uri.getRawPath(),
            uri.getRawQuery(),
            contentType,
            body,
            relativeUrl,
            serverAddress.host,
            isLoopback,
            serverAddress.port,
            serverAddress.domain,
            getHeaders(nettyRequest),
            getCookies(nettyRequest));

    logger.trace("parseRequest: end :{}:{}", nettyRequest.getMethod(), nettyRequest.getUri());
    return request;
  }

  private InputStream readBody(HttpRequest nettyRequest) throws IOException {
    ChannelBuffer b = nettyRequest.getContent();
    if (b instanceof FileChannelBuffer buffer) {
      InputStream body = buffer.getInputStream();
      return maxContentLength == -1 || body.available() < maxContentLength
          ? body
          : new ByteArrayInputStream(new byte[0]);
    } else {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      IOUtils.copy(new ChannelBufferInputStream(b), out);
      byte[] n = out.toByteArray();
      return new ByteArrayInputStream(n);
    }
  }

  private Map<String, Http.Header> getHeaders(HttpRequest nettyRequest) {
    Map<String, Http.Header> headers = new HashMap<>(16);

    for (String key : nettyRequest.headers().names()) {
      List<String> headerValues = unmodifiableList(nettyRequest.headers().getAll(key));
      Http.Header hd = new Http.Header(key.toLowerCase(), headerValues);
      headers.put(hd.name, hd);
    }

    return headers;
  }

  private Map<String, Http.Cookie> getCookies(HttpRequest nettyRequest) {
    Map<String, Http.Cookie> cookies = new HashMap<>(16);
    String value = nettyRequest.headers().get(COOKIE);
    if (value != null) {
      Set<Cookie> cookieSet = ServerCookieDecoder.STRICT.decode(value);
      if (cookieSet != null) {
        for (Cookie cookie : cookieSet) {
          Http.Cookie playCookie = new Http.Cookie(cookie.name(), cookie.value());
          playCookie.path = cookie.path();
          playCookie.domain = cookie.domain();
          playCookie.secure = cookie.isSecure();
          playCookie.httpOnly = cookie.isHttpOnly();
          cookies.put(playCookie.name, playCookie);
        }
      }
    }
    return cookies;
  }

  @Override
  public void exceptionCaught(ChannelHandlerContext ctx, ExceptionEvent e) {
    try {
      // If we get a TooLongFrameException, we got a request exceeding 8k.
      // Log this, we can't call serve500()
      Throwable t = e.getCause();
      if (t instanceof TooLongFrameException) {
        logger.error("Request exceeds 8192 bytes", t);
      }
      e.getChannel().close();
    } catch (Exception ex) {
      logger.error("Failed to handle exception for {}", ctx.getName(), ex);
    }
  }

  private void serve400(Exception e, ChannelHandlerContext ctx, Request request) {
    logger.trace("serve400: begin :{}:{}", request.method, request.path);
    HttpResponse nettyResponse = createHttpResponse(HttpResponseStatus.BAD_REQUEST);
    nettyResponse.headers().set(CONTENT_TYPE, "text/plain");
    printResponse(ctx, nettyResponse, e.getMessage() + '\n');
    logger.trace("serve400: end :{}:{}", request.method, request.path);
  }

  private void serve404(NotFound e, ChannelHandlerContext ctx, Request request) {
    logger.trace("serve404: begin :{}:{}", request.method, request.path);
    String format = Objects.toString(request.format, "txt");
    String contentType = MimeTypes.getContentType("404." + format, "text/plain");

    HttpResponse nettyResponse = createHttpResponse(HttpResponseStatus.NOT_FOUND);
    nettyResponse.headers().set(CONTENT_TYPE, contentType);

    String errorHtml = serverHelper.generateNotFoundResponse(request, format, e);
    printResponse(ctx, nettyResponse, errorHtml);
    logger.trace("serve404: end :{}:{}", request.method, request.path);
  }

  private void printResponse(
      ChannelHandlerContext ctx, HttpResponse nettyResponse, String errorHtml) {
    byte[] bytes = errorHtml.getBytes(Response.current().encoding);
    ChannelBuffer buf = ChannelBuffers.copiedBuffer(bytes);
    setContentLength(nettyResponse, bytes.length);
    nettyResponse.setContent(buf);
    ChannelFuture writeFuture = ctx.getChannel().write(nettyResponse);
    writeFuture.addListener(ChannelFutureListener.CLOSE);
  }

  private void serve500(
      Exception e, ChannelHandlerContext ctx, Request request, Response response) {
    logger.trace("serve500: begin :{}:{}", request.method, request.path);
    HttpResponse nettyResponse = createHttpResponse(HttpResponseStatus.INTERNAL_SERVER_ERROR);
    Charset encoding = response.encoding;

    try {
      flushCookies(request, response, nettyResponse);

      String format = requireNonNullElse(request.format, "txt");
      nettyResponse
          .headers()
          .set("Content-Type", MimeTypes.getContentType("500." + format, "text/plain"));
      try {
        String errorHtml = serverHelper.generateErrorResponse(request, format, e);

        byte[] bytes = errorHtml.getBytes(encoding);
        ChannelBuffer buf = ChannelBuffers.copiedBuffer(bytes);
        setContentLength(nettyResponse, bytes.length);
        nettyResponse.setContent(buf);
        ChannelFuture writeFuture = ctx.getChannel().write(nettyResponse);
        writeFuture.addListener(ChannelFutureListener.CLOSE);
        logger.error(
            "Internal Server Error (500) ({}) :{}:{}",
            e.getClass().getSimpleName(),
            request.method, request.url,
            e);
      } catch (Throwable ex) {
        logger.error(
            "Internal Server Error (500) ({}) :{}:{}",
            e.getClass().getSimpleName(),
            request.method, request.url,
            e);
        logger.error("Error during the 500 response generation :{}:{}", request.method, request.url, ex);
        byte[] bytes = "Internal Error".getBytes(encoding);
        ChannelBuffer buf = ChannelBuffers.copiedBuffer(bytes);
        setContentLength(nettyResponse, bytes.length);
        nettyResponse.setContent(buf);
        ChannelFuture writeFuture = ctx.getChannel().write(nettyResponse);
        writeFuture.addListener(ChannelFutureListener.CLOSE);
      }
    } catch (RuntimeException exxx) {
      try {
        byte[] bytes = "Internal Error".getBytes(encoding);
        ChannelBuffer buf = ChannelBuffers.copiedBuffer(bytes);
        setContentLength(nettyResponse, bytes.length);
        nettyResponse.setContent(buf);
        ChannelFuture writeFuture = ctx.getChannel().write(nettyResponse);
        writeFuture.addListener(ChannelFutureListener.CLOSE);
      } catch (Exception fex) {
        logger.error("(encoding ?) :{}:{}", request.method, request.url, fex);
      }
      throw exxx;
    }
    logger.trace("serve500: end :{}:{}", request.method, request.path);
  }

  private void flushCookies(Request request, Response response, HttpResponse nettyResponse) {
    try {
      Map<String, Http.Cookie> cookies = response.cookies;
      addCookiesToResponse(nettyResponse, cookies);

    } catch (Exception e) {
      logger.error("Failed to flush cookies :{}:{}", request.method, request.path, e);
    }
  }

  private HttpResponse createHttpResponse(HttpResponseStatus status) {
    return new DefaultHttpResponse(HttpVersion.HTTP_1_1, status);
  }

  private void serveStatic(
      RenderStatic renderStatic,
      ChannelHandlerContext ctx,
      Request request,
      Response response,
      HttpRequest nettyRequest,
      MessageEvent e) {
    logger.trace("serveStatic: begin :{}:{}", request.method, request.path);

    HttpResponse nettyResponse = createHttpResponse(HttpResponseStatus.valueOf(response.status));
    try {
      File file = findFile(renderStatic.file);
      if ((file == null || !file.exists())) {
        serve404(new NotFound("The file " + renderStatic.file + " does not exist"), ctx, request);
      } else {
        serveLocalFile(file, request, response, ctx, e, nettyRequest, nettyResponse);
      }
    } catch (Throwable ez) {
      logger.error("serveStatic error :{}:{}", request.method, request.url, ez);
      try {
        HttpResponse errorResponse =
            new DefaultHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.INTERNAL_SERVER_ERROR);
        byte[] bytes = "Internal Error".getBytes(response.encoding);
        ChannelBuffer buf = ChannelBuffers.copiedBuffer(bytes);
        setContentLength(nettyResponse, bytes.length);
        errorResponse.setContent(buf);
        ChannelFuture future = ctx.getChannel().write(errorResponse);
        future.addListener(ChannelFutureListener.CLOSE);
      } catch (Exception ex) {
        logger.error("serveStatic error :{}:{}", request.method, request.url, ex);
      }
    }
    logger.trace("serveStatic: end :{}:{}", request.method, request.path);
  }

  private void serveLocalFile(
      File localFile,
      Request request,
      Response response,
      ChannelHandlerContext ctx,
      MessageEvent e,
      HttpRequest nettyRequest,
      HttpResponse nettyResponse)
      throws FileNotFoundException {
    boolean keepAlive = isKeepAlive(nettyRequest);
    addETag(nettyRequest, nettyResponse, localFile);

    if (nettyResponse.getStatus().equals(HttpResponseStatus.NOT_MODIFIED)) {
      Channel ch = e.getChannel();
      ChannelFuture writeFuture = ch.write(nettyResponse);
      if (!keepAlive) {
        writeFuture.addListener(ChannelFutureListener.CLOSE);
      }
    } else {
      fileService.serve(
          localFile, nettyRequest, nettyResponse, ctx, request, response, e.getChannel());
    }
  }

  private boolean isModified(String eTag, long last, HttpRequest nettyRequest) {
    String ifNoneMatch = nettyRequest.headers().get(IF_NONE_MATCH);
    String ifModifiedSince = nettyRequest.headers().get(IF_MODIFIED_SINCE);
    return serverHelper.isModified(eTag, last, ifNoneMatch, ifModifiedSince);
  }

  private void addETag(HttpRequest nettyRequest, HttpResponse httpResponse, File file) {
    if (Play.mode == Play.Mode.DEV) {
      httpResponse.headers().set(CACHE_CONTROL, "no-cache");
    } else {
      // Check if Cache-Control header is not set
      if (httpResponse.headers().get(CACHE_CONTROL) == null) {
        String maxAge = Play.configuration.getProperty("http.cacheControl", "3600");
        if ("0".equals(maxAge)) {
          httpResponse.headers().set(CACHE_CONTROL, "no-cache");
        } else {
          httpResponse.headers().set(CACHE_CONTROL, "max-age=" + maxAge);
        }
      }
    }
    boolean useETag = Play.configuration.property("http.useETag", "true").hasValue("true");
    long last = file.lastModified();
    String eTag = "\"" + last + "-" + file.hashCode() + "\"";
    if (!isModified(eTag, last, nettyRequest)) {
      if (nettyRequest.getMethod().equals(HttpMethod.GET)) {
        httpResponse.setStatus(HttpResponseStatus.NOT_MODIFIED);
      }
    } else {
      httpResponse
          .headers()
          .set(LAST_MODIFIED, Utils.getHttpDateFormatter().format(new Date(last)));
    }
    if (useETag) {
      httpResponse.headers().set(ETAG, eTag);
    }
  }

  private boolean isKeepAlive(HttpMessage message) {
    return HttpHeaders.isKeepAlive(message)
        && message.getProtocolVersion().equals(HttpVersion.HTTP_1_1);
  }

  private void setContentLength(HttpMessage message, long contentLength) {
    message.headers().set(HttpHeaders.Names.CONTENT_LENGTH, String.valueOf(contentLength));
  }

  private void writeChunk(
      Request playRequest,
      Response playResponse,
      ChannelHandlerContext ctx,
      HttpRequest nettyRequest,
      Object chunk) {
    try {
      if (playResponse.direct == null) {
        playResponse.setHeader("Transfer-Encoding", "chunked");
        playResponse.direct = new LazyChunkedInput();
        copyResponse(ctx, playRequest, playResponse, nettyRequest);
      }
      ((LazyChunkedInput) playResponse.direct).writeChunk(chunk, playResponse.encoding);

      if (this.pipelines.get("ChunkedWriteHandler") != null) {
        ((ChunkedWriteHandler) this.pipelines.get("ChunkedWriteHandler")).resumeTransfer();
      }
      if (this.pipelines.get("SslChunkedWriteHandler") != null) {
        ((ChunkedWriteHandler) this.pipelines.get("SslChunkedWriteHandler")).resumeTransfer();
      }
    } catch (Exception e) {
      throw new UnexpectedException(e);
    }
  }

  private void closeChunked(Response playResponse) {
    ((LazyChunkedInput) playResponse.direct).close();
    if (this.pipelines.get("ChunkedWriteHandler") != null) {
      ((ChunkedWriteHandler) this.pipelines.get("ChunkedWriteHandler")).resumeTransfer();
    }
    if (this.pipelines.get("SslChunkedWriteHandler") != null) {
      ((ChunkedWriteHandler) this.pipelines.get("SslChunkedWriteHandler")).resumeTransfer();
    }
  }
}
