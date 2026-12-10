package org.coolreader.crengine;

import org.coolreader.R;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import javax.net.ssl.SSLException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

import static org.junit.Assert.*;

public class OPDSUtilTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void isXmlFeedContentTypeHandlesNullAndVariants() {
        assertFalse(OPDSUtil.DownloadTask.isXmlFeedContentType(null));
        assertFalse(OPDSUtil.DownloadTask.isXmlFeedContentType("text/html; charset=utf-8"));
        assertTrue(OPDSUtil.DownloadTask.isXmlFeedContentType("application/atom+xml;profile=opds-catalog"));
        assertTrue(OPDSUtil.DownloadTask.isXmlFeedContentType("Application/XML"));
        assertTrue(OPDSUtil.DownloadTask.isXmlFeedContentType("text/xml; charset=utf-8"));
    }

    @Test
    public void sha1HexProducesConsistent40CharDigest() {
        String h1 = OPDSUtil.DownloadTask.sha1Hex("https://example.org/opds");
        String h2 = OPDSUtil.DownloadTask.sha1Hex("https://example.org/opds");
        String h3 = OPDSUtil.DownloadTask.sha1Hex("https://example.org/opds2");
        assertEquals(40, h1.length());
        assertEquals(h1, h2);
        assertNotEquals(h1, h3);
    }

    @Test
    public void cacheEntryRoundTripPreservesBodyAndMetadata() throws Exception {
        File bodyFile = tempFolder.newFile("entry.body");
        File metaFile = tempFolder.newFile("entry.meta");
        byte[] payload = "<feed/>".getBytes(StandardCharsets.UTF_8);

        OPDSUtil.DownloadTask.CacheMeta meta = new OPDSUtil.DownloadTask.CacheMeta();
        meta.timestamp = 1700000000000L;
        meta.etag = "\"abc123\"";
        meta.lastModified = "Wed, 21 Oct 2015 07:28:00 GMT";
        meta.contentType = "application/atom+xml";

        OPDSUtil.writeCacheEntry(bodyFile, metaFile, payload, meta);

        OPDSUtil.DownloadTask.CacheMeta readBack = OPDSUtil.readCacheMeta(metaFile);
        assertNotNull(readBack);
        assertEquals(meta.timestamp, readBack.timestamp);
        assertEquals(meta.etag, readBack.etag);
        assertEquals(meta.lastModified, readBack.lastModified);
        assertEquals(meta.contentType, readBack.contentType);
        assertEquals(payload.length, bodyFile.length());
    }

    @Test
    public void opdsHandlerParsesSearchLinkRelativeUrlsCoversAndAcquisition() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<feed xmlns=\"http://www.w3.org/2005/Atom\">\n"
                + "  <title>Test Catalog</title>\n"
                + "  <link rel=\"search\" type=\"application/atom+xml\" href=\"/opds/search?q={searchTerms}\" />\n"
                + "  <entry>\n"
                + "    <title>Book &amp; Title</title>\n"
                + "    <author><name>Author One</name></author>\n"
                + "    <link rel=\"http://opds-spec.org/image\" type=\"image/png\" href=\"/covers/1_full.png\" />\n"
                + "    <link rel=\"http://opds-spec.org/image/thumbnail\" type=\"image/jpeg\" href=\"/covers/1_thumb.jpg\" />\n"
                + "    <link rel=\"http://opds-spec.org/acquisition\" type=\"application/epub+zip\" href=\"/books/1.epub\" />\n"
                + "    <link rel=\"http://opds-spec.org/acquisition\" type=\"application/fb2+zip\" href=\"/books/1.fb2.zip\" />\n"
                + "  </entry>\n"
                + "</feed>";

        URL feedUrl = new URL("https://example.org/opds/root");
        OPDSUtil.OPDSHandler handler = new OPDSUtil.OPDSHandler(feedUrl);
        SAXParser parser = SAXParserFactory.newInstance().newSAXParser();
        parser.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), handler);

        assertNotNull(handler.docInfo);
        assertNotNull(handler.docInfo.searchLink);
        assertEquals("https://example.org/opds/search?q={searchTerms}", handler.docInfo.searchLink.href);

        assertEquals(1, handler.entries.size());
        OPDSUtil.EntryInfo entry = handler.entries.get(0);
        assertEquals("Book & Title", entry.title);
        assertEquals("Author One", entry.getAuthors());
        // Thumbnail is preferred over full image when both are present
        assertEquals("https://example.org/covers/1_thumb.jpg", entry.icon);

        OPDSUtil.LinkInfo best = entry.getBestAcquisitionLink();
        assertNotNull(best);
        assertEquals("application/fb2+zip", best.type);
        assertEquals("https://example.org/books/1.fb2.zip", best.href);
        assertEquals("https://example.org/covers/1_full.png", entry.coverImage);
    }

    @Test
    public void opdsHandlerParsesOpenSearchDescriptorNextLinkCategoriesAndLanguage() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<feed xmlns=\"http://www.w3.org/2005/Atom\" xmlns:dc=\"http://purl.org/dc/terms/\">\n"
                + "  <title>Next Test</title>\n"
                + "  <link rel=\"search\" type=\"application/opensearchdescription+xml\" href=\"/opensearch.xml\" />\n"
                + "  <link rel=\"next\" type=\"application/atom+xml;profile=opds-catalog\" href=\"/opds?page=2\" />\n"
                + "  <entry>\n"
                + "    <title>Novel</title>\n"
                + "    <dc:language>ru</dc:language>\n"
                + "    <category label=\"Sci-Fi\" />\n"
                + "    <summary type=\"html\">&lt;p&gt;First &amp;amp; second&lt;/p&gt;</summary>\n"
                + "    <link rel=\"http://opds-spec.org/acquisition\" type=\"application/epub+zip\" href=\"/b/1.epub\" />\n"
                + "    <link rel=\"http://opds-spec.org/acquisition\" type=\"application/fb2+zip\" href=\"/b/1.fb2.zip\" />\n"
                + "  </entry>\n"
                + "</feed>";

        URL feedUrl = new URL("https://example.org/opds?page=1");
        OPDSUtil.OPDSHandler handler = new OPDSUtil.OPDSHandler(feedUrl);
        SAXParserFactory.newInstance().newSAXParser()
                .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), handler);

        assertNotNull(handler.docInfo.openSearchDescriptionLink);
        assertEquals("https://example.org/opensearch.xml", handler.docInfo.openSearchDescriptionLink.href);
        assertNotNull(handler.docInfo.nextLink);
        assertEquals("https://example.org/opds?page=2", handler.docInfo.nextLink.href);

        OPDSUtil.EntryInfo entry = handler.entries.get(0);
        assertEquals("ru", entry.language);
        assertEquals(1, entry.categories.size());
        assertEquals("Sci-Fi", entry.categories.get(0));
        assertEquals("First & second", entry.getDescription());

        OPDSUtil.LinkInfo epub = entry.getPreferredAcquisitionLink("epub");
        assertNotNull(epub);
        assertEquals("application/epub+zip", epub.type);

        OPDSUtil.LinkInfo ask = entry.getPreferredAcquisitionLink("");
        assertNotNull(ask);
        assertEquals("application/fb2+zip", ask.type);

        OPDSUtil.LinkInfo unavailable = entry.getPreferredAcquisitionLink("rtf");
        assertNotNull(unavailable);
        assertEquals("application/fb2+zip", unavailable.type);
    }

    @Test
    public void extractOpenSearchTemplatePrefersAtomUrlAndResolvesRelative() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<OpenSearchDescription xmlns=\"http://a9.com/-/spec/opensearch/1.1/\">\n"
                + "  <ShortName>Library</ShortName>\n"
                + "  <Url type=\"text/html\" template=\"/search?q={searchTerms}\" />\n"
                + "  <Url type=\"application/atom+xml;profile=opds-catalog\" template=\"/opds/search?q={searchTerms}\" />\n"
                + "</OpenSearchDescription>";
        String template = OPDSUtil.extractOpenSearchTemplate(
                new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)),
                new URL("https://lib.example.org/opds/opensearch.xml"));
        assertEquals("https://lib.example.org/opds/search?q={searchTerms}", template);
    }

    @Test
    public void formatOpdsAnnotationCleansHtmlAndPreservesParagraphs() {
        String raw = "<p>First line<br/>second line</p><p>Second paragraph &mdash; &laquo;test&raquo;</p>";
        String formatted = OPDSUtil.EntryInfo.formatOpdsAnnotation(raw);
        assertEquals("First line\nsecond line\n\nSecond paragraph — «test»", formatted);
    }

    @Test
    public void trimCacheDirEvictsOldestEntriesOverCap() throws Exception {
        File cacheDir = tempFolder.newFolder("opds_cache");
        for (int i = 0; i < 4; i++) {
            File body = new File(cacheDir, "item" + i + ".body");
            File meta = new File(cacheDir, "item" + i + ".meta");
            try (FileOutputStream fos = new FileOutputStream(body)) {
                fos.write(new byte[100]);
            }
            try (FileOutputStream fos = new FileOutputStream(meta)) {
                fos.write("timestamp=1\n".getBytes(StandardCharsets.US_ASCII));
            }
            long ts = 1000000L + i * 10000L;
            body.setLastModified(ts);
            meta.setLastModified(ts);
        }

        // Total = 400 bytes > maxBytes = 250 -> target = 200 (2 items kept: item2 and item3)
        OPDSUtil.trimCacheDir(cacheDir, 250);

        assertFalse(new File(cacheDir, "item0.body").exists());
        assertFalse(new File(cacheDir, "item0.meta").exists());
        assertFalse(new File(cacheDir, "item1.body").exists());
        assertFalse(new File(cacheDir, "item1.meta").exists());
        assertTrue(new File(cacheDir, "item2.body").exists());
        assertTrue(new File(cacheDir, "item3.body").exists());
    }

    @Test
    public void classifyErrorStringResMapsHttpAndNetworkErrors() {
        assertEquals(R.string.opds_error_auth, OPDSUtil.classifyErrorStringRes(401, null));
        assertEquals(R.string.opds_error_auth, OPDSUtil.classifyErrorStringRes(403, null));
        assertEquals(R.string.opds_error_not_found, OPDSUtil.classifyErrorStringRes(404, null));
        assertEquals(R.string.opds_error_rate_limit, OPDSUtil.classifyErrorStringRes(429, null));
        assertEquals(R.string.opds_error_server, OPDSUtil.classifyErrorStringRes(503, null));
        assertEquals(R.string.opds_error_timeout, OPDSUtil.classifyErrorStringRes(-1, new SocketTimeoutException("timeout")));
        assertEquals(R.string.opds_error_network, OPDSUtil.classifyErrorStringRes(-1, new UnknownHostException("host")));
        assertEquals(R.string.opds_error_network, OPDSUtil.classifyErrorStringRes(-1, new ConnectException("refused")));
        assertEquals(R.string.opds_error_ssl, OPDSUtil.classifyErrorStringRes(-1, new SSLException("handshake")));
    }

    @Test
    public void normalizeCatalogUrlHandlesSchemesAndInvalidInputs() {
        assertEquals("https://flibusta.is/opds", OPDSUtil.normalizeCatalogUrl("  flibusta.is/opds  "));
        assertEquals("http://localhost:8080/opds", OPDSUtil.normalizeCatalogUrl("http://localhost:8080/opds"));
        assertEquals("orobot://flibustaheze3.onion/opds", OPDSUtil.normalizeCatalogUrl("orobot://flibustaheze3.onion/opds"));
        assertNull(OPDSUtil.normalizeCatalogUrl("   "));
        assertNull(OPDSUtil.normalizeCatalogUrl("http://"));
    }

    @Test
    public void flibustaDjvuBookWithRelatedAuthorLinkIsNotTreatedAsFolder() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<feed xmlns=\"http://www.w3.org/2005/Atom\">\n"
                + "  <title>Результат поиска</title>\n"
                + "  <entry>\n"
                + "    <title>Эрих Фромм</title>\n"
                + "    <author><name>Бабосов Евгений Михайлович</name></author>\n"
                + "    <link href=\"/opds/author/209218\" rel=\"related\" type=\"application/atom+xml\" title=\"Все книги автора\" />\n"
                + "    <link href=\"/opds/sequencebooks/56066\" rel=\"related\" type=\"application/atom+xml\" title=\"Все книги серии\" />\n"
                + "    <link href=\"/b/537641/download\" rel=\"http://opds-spec.org/acquisition/open-access\" type=\"application/djvu\" />\n"
                + "  </entry>\n"
                + "</feed>";

        OPDSUtil.OPDSHandler handler = new OPDSUtil.OPDSHandler(new URL("https://flibusta.is/opds/search?searchType=books&searchTerm=test"));
        SAXParserFactory.newInstance().newSAXParser()
                .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), handler);

        assertEquals(1, handler.entries.size());
        OPDSUtil.EntryInfo entry = handler.entries.get(0);
        assertNull(entry.link);
        assertEquals(2, entry.relatedLinks.size());
        assertTrue(entry.hasAnyAcquisitionLink());
        assertFalse(entry.hasSupportedAcquisitionLink());
        assertEquals("https://flibusta.is/b/537641/download", entry.getAllAcquisitionLinks().get(0).href);
    }

    @Test
    public void fallbackSearchTermsAndUrlRewriteWorkForMultiWordQueries() {
        ArrayList<String> twoWords = OPDSUtil.buildFallbackSearchTerms("  Эрих Фромм ");
        assertEquals(2, twoWords.size());
        assertEquals("Фромм", twoWords.get(0));
        assertEquals("Эрих", twoWords.get(1));

        assertTrue(OPDSUtil.buildFallbackSearchTerms("Фромм").isEmpty());
        assertTrue(OPDSUtil.buildFallbackSearchTerms("   ").isEmpty());

        String url = "https://flibusta.is/opds/search?searchType=authors&searchTerm=%D0%AD%D1%80%D0%B8%D1%85%20%D0%A4%D1%80%D0%BE%D0%BC%D0%BC";
        assertEquals("Эрих Фромм", OPDSUtil.extractSearchTermFromUrl(url));
        String replaced = OPDSUtil.replaceSearchTermInUrl(url, "Фромм Е");
        assertEquals("https://flibusta.is/opds/search?searchType=authors&searchTerm=%D0%A4%D1%80%D0%BE%D0%BC%D0%BC%20%D0%95", replaced);
    }

    @Test
    public void mimeExtensionAndByteSizeFormattingWork() {
        assertEquals("djvu", OPDSUtil.extensionFromMimeType("application/djvu; charset=binary"));
        assertEquals("pdf", OPDSUtil.extensionFromMimeType("application/pdf"));
        assertEquals("fb2.zip", OPDSUtil.extensionFromMimeType("application/fb2+zip"));
        assertEquals("DJVU", OPDSUtil.formatLabelFromMimeType("application/djvu"));
        assertEquals("512 B", OPDSUtil.formatByteSize(512));
        assertEquals("24 KB", OPDSUtil.formatByteSize(24 * 1024));
        assertEquals("1.5 MB", OPDSUtil.formatByteSize((long) (1.5 * 1024 * 1024)));
    }
}

