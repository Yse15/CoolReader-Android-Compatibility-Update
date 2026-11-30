/*
 * CoolReader for Android
 * Copyright (C) 2011,2012,2014,2015,2020 Vadim Lopatin <coolreader.org@gmail.com>
 * Copyright (C) 2012 Daniel Savard <daniels@xsoli.com>
 * Copyright (C) 2018 Aleksey Chernov <valexlin@gmail.com>
 *
 * Modified 2024-11-26: Transport hygiene (removed http.keepAlive=false and global
 *   trust-all SSLSocketFactory, fixed Basic auth prefix, safe redirect handling,
 *   buffered ProgressInputStream.read) and disk cache (sha1 key, TTL + ETag/Last-Modified 304).
 *   (This fork: https://github.com/Yse15/CoolReader-Android-Compatibility-Update)
 *
 * This program is free software: you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation, either version 2
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */

package org.coolreader.crengine;

import android.annotation.SuppressLint;

import org.coolreader.CoolReader;
import org.coolreader.crengine.Engine.DelayedProgress;
import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Authenticator;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.URL;
import java.net.URLConnection;
import java.security.MessageDigest;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Properties;
import java.util.Stack;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

@SuppressLint("SimpleDateFormat")
public class OPDSUtil {

	public static final boolean EXTENDED_LOG = false; // set to false for production
    public static final int CONNECT_TIMEOUT = 15000;
    public static final int READ_TIMEOUT = 15000;
	/*
<?xml version="1.0" encoding="utf-8"?>
<feed xmlns:opensearch="http://a9.com/-/spec/opensearch/1.1/" xmlns:relevance="http://a9.com/-/opensearch/extensions/relevance/1.0/" 
xmlns="http://www.w3.org/2005/Atom" 
xml:base="http://lib.ololo.cc/opds/">
<id>http://lib.ololo.cc/opds/</id>
<updated>2011-05-31T10:28:22+04:00</updated>
<title>OPDS: lib.ololo.cc</title>
<subtitle>Librusec mirror.</subtitle>
<author>
  <name>ololo team</name>
  <uri>http://lib.ololo.cc</uri><email>libololo@gmail.com</email>
</author>
<icon>http://lib.ololo.cc/book.png</icon>
<link rel="self" title="This Page" type="application/atom+xml" href="/opds/"/>
<link rel="alternate" type="text/html" title="HTML Page" href="/"/>
<entry>
   <updated>2011-05-31T10:28:22+04:00</updated>
   <id>http://lib.ololo.cc/opds/asearch/</id>
   <title>sample type</title>
   <content type="text">sample content</content>
   <link type="application/atom+xml" href="http://lib.ololo.cc/opds/asearch/"/>
</entry>
</feed>
	 */
	/**
	 * Callback interface for OPDS.
	 */
	public interface DownloadCallback {
		/**
		 * Some entries are downloaded.
		 * @param doc is document
		 * @param entries is list of entries to add
		 */
		public boolean onEntries( DocInfo doc, Collection<EntryInfo> entries );
		/**
		 * All entries are downloaded.
		 * @param doc is document
		 * @param entries is list of entries to add
		 */
		public boolean onFinish( DocInfo doc, Collection<EntryInfo> entries );
		/**
		 * Before download: request filename to save as.
		 */
		public File onDownloadStart( String type, String url );
		/**
		 * Download progress
		 */
		public void onDownloadProgress( String type, String url, int percent );
		/**
		 * Book is downloaded.
		 */
		public void onDownloadEnd( String type, String url, File file );
		/**
		 * Error occured
		 */
		public void onError( String message );
	}
	
	public static class DocInfo {
		public String id;
		public long updated;
		public String title;
		public String subtitle;
		public String icon;
		public String language;
		public LinkInfo selfLink;
		public LinkInfo alternateLink;
		public LinkInfo nextLink;
		public LinkInfo searchLink;
	}
	
	public static String dirPath(String filePath) {
		int pos = filePath.lastIndexOf("/");
		if (pos < 0)
			return filePath;
		return filePath.substring(0, pos+1);
	}
	
	public static class LinkInfo {
		public String href;
		public String rel;
		public String title;
		public String type;
		public LinkInfo( URL baseURL, Attributes attributes ) {
			rel = attributes.getValue("rel");
			type = attributes.getValue("type");
			title = attributes.getValue("title");
			href = convertHref( baseURL, attributes.getValue("href") );
		}
		public static String convertHref( URL baseURL, String href ) {
			if ( href==null )
				return href;
			String port = "";
			if (baseURL.getPort() != 80 && baseURL.getPort() > 0)
				port = ":" + baseURL.getPort();
			String hostPort = baseURL.getHost() + port;
			if ( href.startsWith("//") )
				return baseURL.getProtocol() + ":" + href;
			if ( href.startsWith("/") )
				return baseURL.getProtocol() + "://" + hostPort + href;
			if ( !href.startsWith("http://") && !href.startsWith("https://") ) {
				String dir = dirPath(baseURL.getPath());
				if (!dir.endsWith("/"))
					dir = dir + "/";
				return baseURL.getProtocol() + "://" + hostPort + dir + href;
			}
			return href;
		}
		public boolean isValid() {
			return href!=null && href.length()!=0;
		}
		public int getPriority() {
			if ( type==null )
				return 0;
			DocumentFormat df = DocumentFormat.byMimeType(type);
			if ( rel!=null && rel.indexOf("acquisition")<0 && df!=DocumentFormat.FB2 && df!=DocumentFormat.EPUB 
					&& df!=DocumentFormat.RTF && df!=DocumentFormat.DOC)
				return 0;
			return df!=null ? df.getPriority() : 0;
		}
		@Override
		public String toString() {
			return "[ rel=" + rel + ", type=" + type
					+ ", title=" + title + ", href=" + href + "]";
		}
		
	}
	
	public static class AuthorInfo {
		public String name;
		public String uri;
	}
	
	public static class EntryInfo {
		public String id;
		public long updated;
		public String title="";
		public String content="";
		public String summary="";
		public LinkInfo link;
		public ArrayList<LinkInfo> links = new ArrayList<LinkInfo>();
		public String icon;
		public ArrayList<String> categories = new ArrayList<String>(); 
		public ArrayList<AuthorInfo> authors = new ArrayList<AuthorInfo>(); 
		public LinkInfo getBestAcquisitionLink() {
			LinkInfo best = null;
			int bestPriority = 0; 
			for ( LinkInfo link : links ) {
				//boolean isAcquisition = link.rel!=null && link.rel.indexOf("acquisition")>=0;
				int priority = link.getPriority();
				if (priority>0 && priority>bestPriority) {
					if ( link.getPriority()>0 && (best==null || best.getPriority()<link.getPriority()) ) {
						best = link;
						bestPriority = priority;
					}
				}
			}
			return best;
		}
		public ArrayList<LinkInfo> getAcquisitionLinks() {
			ArrayList<LinkInfo> result = new ArrayList<LinkInfo>();
			for ( LinkInfo link : links ) {
				if ( link.getPriority() > 0 ) {
					boolean duplicate = false;
					for ( LinkInfo existing : result ) {
						if ( existing.href != null && existing.href.equals(link.href) ) {
							duplicate = true;
							break;
						}
					}
					if ( !duplicate )
						result.add(link);
				}
			}
			java.util.Collections.sort(result, (a, b) -> Integer.compare(b.getPriority(), a.getPriority()));
			return result;
		}
		public String getAuthors() {
			if ( authors.size()==0 )
				return null;
			StringBuilder buf = new StringBuilder(100);
			for ( AuthorInfo a : authors ) {
				if ( buf.length()>0 )
					buf.append(", ");
				buf.append(a.name);
			}
			return buf.toString();
		}
	}
	
	public static class OPDSHandler extends DefaultHandler {
		private URL url;
		DocInfo docInfo = new DocInfo(); 
		private EntryInfo entryInfo = new EntryInfo(); 
		ArrayList<EntryInfo> entries = new ArrayList<EntryInfo>(); 
		private Stack<String> elements = new Stack<String>();
		//private Attributes currentAttributes;
		private AuthorInfo authorInfo;
		private boolean insideFeed;
		private boolean insideEntry;
		private boolean insideEntryTitle;
		//private boolean singleEntry;
		private int level = 0;
		//2011-05-31T10:28:22+04:00
		private static SimpleDateFormat tsFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ"); 
		private static SimpleDateFormat tsFormat2 = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'");
		public OPDSHandler( URL url ) {
			this.url = url;
		}
		public void setUrl(URL url) {
			this.url = url;
		}
		private long parseTimestamp( String ts ) {
			if ( ts==null )
				return 0;
			ts = ts.trim();
			try {
				if ( ts.length()=="2010-01-10T10:01:10Z".length() )
					return tsFormat2.parse(ts).getTime();
				if ( ts.length()=="2011-11-11T11:11:11+67:87".length()&& ts.lastIndexOf(":")==ts.length()-3 ) {
					ts = ts.substring(0, ts.length()-3) + ts.substring(0, ts.length()-2);
					return tsFormat.parse(ts).getTime();
				}
				if ( ts.length()=="2011-11-11T11:11:11+6787".length()) {
					return tsFormat.parse(ts).getTime();
				}
			} catch (ParseException e) {
			}
			L.e("cannot parse timestamp " + ts);
			return 0;
		}
		
		@Override
		public void characters(char[] ch, int start, int length)
				throws SAXException {
			super.characters(ch, start, length);
			
			String raw = new String(ch, start, length);
			String s = raw.trim();
			if (s.length()==0 || (s.length()==1 && s.charAt(0) == '\n') )
				return; // ignore empty line
			//L.d(tab() + "  {" + s + "}");
			String currentElement = elements.peek();
			if ( currentElement==null )
				return;
			if ( insideFeed ) {
				if ( "id".equals(currentElement) ) {
					if ( insideEntry )
						entryInfo.id = s;
					else
						docInfo.id = s;
				} else if ( "updated".equals(currentElement) ) {
					long ts = parseTimestamp(s);
					if ( insideEntry )
						entryInfo.updated = ts;
					else
						docInfo.updated = ts;
				} else if ( "title".equals(currentElement) ) {
					if ( !insideEntry ) {
						docInfo.title = (docInfo.title == null ? "" : docInfo.title) + raw;
					} else {
						entryInfo.title = entryInfo.title + raw;
					}
				} else if ( "summary".equals(currentElement) ) {
					if ( insideEntry )
						entryInfo.summary = entryInfo.summary + raw;
				} else if ( "name".equals(currentElement) ) {
					if ( authorInfo != null )
						authorInfo.name = s;
				} else if ( "uri".equals(currentElement) ) {
					if ( authorInfo!=null )
						authorInfo.uri = s;
				} else if ( "icon".equals(currentElement) ) {
					if ( !insideEntry )
						docInfo.icon = s;
					else
						entryInfo.icon = s;
				} else if ( "link".equals(currentElement) ) {
					// rel, type, title, href
//					if ( !insideEntry )
//						docInfo.icon = s;
//					else
//						entryInfo.icon = s;
				} else if ( "content".equals(currentElement) ) {
					if ( insideEntry )
						entryInfo.content = entryInfo.content + raw;
				} else if ( "subtitle".equals(currentElement) ) {
					if ( !insideEntry )
						docInfo.subtitle = s;
				} else if ( "language".equals(currentElement) ) {
					if ( !insideEntry )
						docInfo.language = s;
				} else if ( insideEntryTitle ) {
					entryInfo.title = entryInfo.title + raw;
				}
			}
		}

		@Override
		public void endDocument() throws SAXException {
			super.endDocument();
			if (EXTENDED_LOG) L.d("endDocument: " + entries.size() + " entries parsed");
			if (EXTENDED_LOG) 
				for ( EntryInfo entry : entries ) {
					L.d("   " + entry.title + " : " + entry.link.toString());
				}
		}

		private String tab() {
			if ( level<=1 )
				return "";
			StringBuffer buf = new StringBuffer(level*2);
			for ( int i=1; i<level; i++ )
				buf.append("  ");
			return buf.toString();
		}
		
		@Override
		public void startElement(String uri, String localName,
				String qName, Attributes attributes)
				throws SAXException {
			super.startElement(uri, localName, qName, attributes);
			if ( qName!=null && qName.length()>0 )
				localName = qName;
			level++;
			//L.d(tab() + "<" + localName + ">");
			//currentAttributes = attributes;
			elements.push(localName);
			//String currentElement = elements.peek();
			if ( !insideFeed && "feed".equals(localName) ) {
				insideFeed = true;
			} else if ( "entry".equals(localName) ) {
				if ( !insideFeed ) {
					insideFeed = true;
					//singleEntry = true;
				}
				insideEntry = true;
				entryInfo = new EntryInfo();
			} else if ( "category".equals(localName) ) {
				if ( insideEntry ) {
					String category = attributes.getValue("label");
					if ( category!=null )
						entryInfo.categories.add(category);
				}
			} else if ( "id".equals(localName) ) {
				
			} else if ( "updated".equals(localName) ) {
				
			} else if ( "title".equals(localName) ) {
				insideEntryTitle = insideEntry;
			} else if ( "name".equals(localName) ) {

			} else if ( "link".equals(localName) ) {
				LinkInfo link = new LinkInfo(url, attributes);
				if ( link.isValid() && insideFeed ) {
					if (EXTENDED_LOG) L.d(tab()+link.toString());
					if ( insideEntry ) {
						if ( link.type!=null ) {
							entryInfo.links.add(link);
							int priority = link.getPriority();
							if ( link.type.startsWith("application/atom+xml") ) {
								if (entryInfo.link == null || !entryInfo.link.type.startsWith("application/atom+xml"))
									entryInfo.link = link;
							} else if ( link.type.startsWith("image/") &&
									("http://opds-spec.org/image/thumbnail".equals(link.rel)
									|| "http://opds-spec.org/thumbnail".equals(link.rel)
									|| "x-stanza-cover-image-thumbnail".equals(link.rel)) ) {
								entryInfo.icon = link.href;
							} else if ( link.type.startsWith("image/") &&
									("http://opds-spec.org/image".equals(link.rel)
									|| "http://opds-spec.org/cover".equals(link.rel)
									|| "x-stanza-cover-image".equals(link.rel)) ) {
								if (entryInfo.icon == null)
									entryInfo.icon = link.href;
							} else if (priority>0 && (entryInfo.link==null || entryInfo.link.getPriority()<priority)) {
								entryInfo.link = link;
							}
						}
					} else {
						if ( "self".equals(link.rel) )
							docInfo.selfLink = link;
						else if ( "alternate".equals(link.rel) )
							docInfo.alternateLink = link;
						else if ( "next".equals(link.rel) )
							docInfo.nextLink = link;
						else if ( "search".equals(link.rel) && link.type != null && link.type.startsWith("application/atom+xml") )
							docInfo.searchLink = link;
					}
				}
			} else if ( "author".equals(localName) ) {
				authorInfo = new AuthorInfo();
			}
		}
		
		@Override
		public void endElement(String uri, String localName,
				String qName) throws SAXException {
			super.endElement(uri, localName, qName);
			if ( qName!=null && qName.length()>0 )
				localName = qName;
			//L.d(tab() + "</" + localName + ">");
			//String currentElement = elements.peek();
			if ( insideFeed && "feed".equals(localName) ) {
				insideFeed = false;
			} else if ( "title".equals(localName) ) {
				insideEntryTitle = false;
				if (insideEntry && entryInfo != null && entryInfo.title != null)
					entryInfo.title = entryInfo.title.trim();
				else if (!insideEntry && docInfo.title != null)
					docInfo.title = docInfo.title.trim();
			} else if ( "entry".equals(localName) ) {
				if ( !insideFeed || !insideEntry )
					throw new SAXException("unexpected element " + localName);
				if (entryInfo.summary != null)
					entryInfo.summary = entryInfo.summary.trim();
				if (entryInfo.content != null)
					entryInfo.content = entryInfo.content.trim();
				if ( entryInfo.link!=null || entryInfo.getBestAcquisitionLink()!=null ) {
					entries.add(entryInfo);
				}
				insideEntry = false;
				entryInfo = null;
			} else if ( "author".equals(localName) ) {
				if (insideEntry) {
					if ( authorInfo!=null && authorInfo.name!=null )
						entryInfo.authors.add(authorInfo);
				}
				authorInfo = null;
			} 
			//currentAttributes = null;
			if ( level>0 )
				level--;
		}

		@Override
		public void startDocument() throws SAXException {
			// TODO Auto-generated method stub
			super.startDocument();
		}

	}
	
	public static class DownloadTask {
		final private CoolReader coolReader; 
		private URL url;
		private String username;
		private String password;
		final private String expectedType;
		final private String referer;
		final private String defaultFileName;
		final private DownloadCallback callback;
		private String progressMessage = "Dowloading...";
		private HttpURLConnection connection;
		private DelayedProgress delayedProgress;
		OPDSHandler handler;
		public DownloadTask(CoolReader coolReader, URL url, String defaultFileName, String expectedType, String referer, DownloadCallback callback, String username, String password) {
			this.url = url;
			this.coolReader = coolReader;
			this.callback = callback; 
			this.referer = referer;
			this.expectedType = expectedType;
			this.defaultFileName = defaultFileName;
			this.username = username;
			this.password = password;
			L.d("Created DownloadTask for " + url);
		}
		private void setProgressMessage( String url, int totalSize ) {
			progressMessage = coolReader.getString(org.coolreader.R.string.progress_downloading) + " " + url;
			if ( totalSize>0 )
				progressMessage = progressMessage + " (" + totalSize + ")";
		}
		// call in GUI thread only!
		private void hideProgress() {
			if ( progressShown && Services.getEngine() != null)
				Services.getEngine().hideProgress();
			if ( delayedProgress != null ) {
				delayedProgress.cancel();
				delayedProgress.hide();
			}
		}
		private void onError(final String msg) {
			if (cancelled)
				return;
			BackgroundThread.instance().executeGUI(() -> {
				hideProgress();
				if (!cancelled)
					callback.onError(msg);
			});
		}
		private void parseFeed( InputStream is ) throws Exception {
			try {
				if (handler==null)
					handler = new OPDSHandler(url);
				else
					handler.setUrl(url); // download next part
				String[] namespaces = new String[] { 
                        "access", "http://www.bloglines.com/about/specs/fac-1.0",
                        "admin", "http://webns.net/mvcb/",
                        "ag", "http://purl.org/rss/1.0/modules/aggregation/",
                        "annotate", "http://purl.org/rss/1.0/modules/annotate/",
                        "app", "http://www.w3.org/2007/app",
                        "atom", "http://www.w3.org/2005/Atom",
                        "audio", "http://media.tangent.org/rss/1.0/",
                        "blogChannel", "http://backend.userland.com/blogChannelModule",
                        "cc", "http://web.resource.org/cc/",
                        "cf", "http://www.microsoft.com/schemas/rss/core/2005",
                        "company", "http://purl.org/rss/1.0/modules/company",
                        "content", "http://purl.org/rss/1.0/modules/content/",
                        "conversationsNetwork", "http://conversationsnetwork.org/rssNamespace-1.0/",
                        "cp", "http://my.theinfo.org/changed/1.0/rss/",
                        "creativeCommons", "http://backend.userland.com/creativeCommonsRssModule",
                        "dc", "http://purl.org/dc/elements/1.1/",
                        "dcterms", "http://purl.org/dc/terms/",
                        "email", "http://purl.org/rss/1.0/modules/email/",
                        "ev", "http://purl.org/rss/1.0/modules/event/",
                        "feedburner", "http://rssnamespace.org/feedburner/ext/1.0",
                        "fh", "http://purl.org/syndication/history/1.0",
                        "foaf", "http://xmlns.com/foaf/0.1/",
                        "foaf", "http://xmlns.com/foaf/0.1",
                        "geo", "http://www.w3.org/2003/01/geo/wgs84_pos#",
                        "georss", "http://www.georss.org/georss",
                        "geourl", "http://geourl.org/rss/module/",
                        "g", "http://base.google.com/ns/1.0",
                        "gml", "http://www.opengis.net/gml",
                        "icbm", "http://postneo.com/icbm",
                        "image", "http://purl.org/rss/1.0/modules/image/",
                        "indexing", "urn:atom-extension:indexing",
                        "itunes", "http://www.itunes.com/dtds/podcast-1.0.dtd",
                        "kml20", "http://earth.google.com/kml/2.0",
                        "kml21", "http://earth.google.com/kml/2.1",
                        "kml22", "http://www.opengis.net/kml/2.2",
                        "l", "http://purl.org/rss/1.0/modules/link/",
                        "mathml", "http://www.w3.org/1998/Math/MathML",
                        "media", "http://search.yahoo.com/mrss/",
                        "openid", "http://openid.net/xmlns/1.0",
                        "opensearch10", "http://a9.com/-/spec/opensearchrss/1.0/",
                        "opensearch", "http://a9.com/-/spec/opensearch/1.1/",
                        "opml", "http://www.opml.org/spec2",
                        "rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#",
                        "rdfs", "http://www.w3.org/2000/01/rdf-schema#",
                        "ref", "http://purl.org/rss/1.0/modules/reference/",
                        "reqv", "http://purl.org/rss/1.0/modules/richequiv/",
                        "rss090", "http://my.netscape.com/rdf/simple/0.9/",
                        "rss091", "http://purl.org/rss/1.0/modules/rss091#",
                        "rss1", "http://purl.org/rss/1.0/",
                        "rss11", "http://purl.org/net/rss1.1#",
                        "search", "http://purl.org/rss/1.0/modules/search/",
                        "slash", "http://purl.org/rss/1.0/modules/slash/",
                        "ss", "http://purl.org/rss/1.0/modules/servicestatus/",
                        "str", "http://hacks.benhammersley.com/rss/streaming/",
                        "sub", "http://purl.org/rss/1.0/modules/subscription/",
                        "svg", "http://www.w3.org/2000/svg",
                        "sx", "http://feedsync.org/2007/feedsync",
                        "sy", "http://purl.org/rss/1.0/modules/syndication/",
                        "taxo", "http://purl.org/rss/1.0/modules/taxonomy/",
                        "thr", "http://purl.org/rss/1.0/modules/threading/",
                        "thr", "http://purl.org/syndication/thread/1.0",
                        "trackback", "http://madskills.com/public/xml/rss/module/trackback/",
                        "wfw", "http://wellformedweb.org/CommentAPI/",
                        "wiki", "http://purl.org/rss/1.0/modules/wiki/",
                        "xhtml", "http://www.w3.org/1999/xhtml",
                        "xlink", "http://www.w3.org/1999/xlink",
                        "xrd", "xri://$xrd*($v*2.0)",
                        "xrds", "xri://$xrds"
				};
				for ( int i=0; i<namespaces.length-1; i+=2 )
					handler.startPrefixMapping(namespaces[i], namespaces[i+1]);
				SAXParserFactory spf = SAXParserFactory.newInstance();
				spf.setValidating(false);
//				spf.setNamespaceAware(true);
//				spf.setFeature("http://xml.org/sax/features/namespaces", false);
				SAXParser sp = spf.newSAXParser();
				java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
				byte[] buf = new byte[8192];
				int n;
				while ((n = is.read(buf)) >= 0) {
					if (n > 0)
						baos.write(buf, 0, n);
				}
				String xml = baos.toString("UTF-8")
						.replace("&nbsp;", "&#160;")
						.replace("&ndash;", "&#8211;")
						.replace("&mdash;", "&#8212;")
						.replace("&laquo;", "&#171;")
						.replace("&raquo;", "&#187;");
				sp.parse(new ByteArrayInputStream(xml.getBytes("UTF-8")), handler);
			} catch (SAXException se) {
				L.e("sax error", se);
				throw se;
			} catch (IOException ioe) {
				L.e("sax parse io error", ioe);
				throw ioe;
			}
		}
		
		private File generateFileName( File outDir, String fileName, String type, boolean isZip ) {
			DocumentFormat fmt = type!=null ? DocumentFormat.byMimeType(type) : null;
			//DocumentFormat fmtext = fileName!=null ? DocumentFormat.byExtension(fileName) : null;
			if ( fileName==null )
				fileName = "noname";
			String ext = null;
			if ( fileName.lastIndexOf(".")>0 ) {
				ext = fileName.substring(fileName.lastIndexOf(".")+1);
				fileName = fileName.substring(0, fileName.lastIndexOf("."));
			}
			fileName = Utils.transcribeFileName( fileName );
			if ( fmt!=null ) {
				if ( fmt==DocumentFormat.FB2 && isZip )
					ext = ".fb2.zip";
				else
					ext = fmt.getExtensions()[0].substring(1);
			}
			for (int i=0; i<1000; i++ ) {
				String fn = fileName + (i==0 ? "" : "(" + i + ")") + "." + ext; 
				File f = new File(outDir, fn);
				if ( !f.exists() && !f.isDirectory() )
					return f;
			}
			return null;
		}
		private void downloadBook( final String type, final String url, InputStream is, int contentLength, final String fileName, final boolean isZip ) throws Exception {
			L.d("Download requested: " + type + " " + url + " " + contentLength);
			DocumentFormat fmt = DocumentFormat.byMimeType(type);
			if ( fmt==null ) {
				L.d("Download: unknown type " + type);
				throw new Exception("Unknown file type " + type);
			}
			final File outDir = BackgroundThread.instance().callGUI(new Callable<File>() {
				@Override
				public File call() throws Exception {
					return callback.onDownloadStart(type, url);
				}
			});
			if ( outDir==null ) {
				L.d("Cannot find writable location for downloaded file " + url);
				throw new Exception("Cannot save file " + url);
			}
			final File outFile = generateFileName( outDir, fileName, type, isZip );
			if ( outFile==null ) {
				L.d("Cannot generate file name");
				throw new Exception("Cannot generate file name");
			}
			L.d("Creating file: " + outFile.getAbsolutePath());
			if ( outFile.exists() || !outFile.createNewFile() ) {
				L.d("Cannot create file " + outFile.getAbsolutePath());
				throw new Exception("Cannot create file");
			}
			
			L.d("Download started: " + outFile.getAbsolutePath());
//			long lastTs = System.currentTimeMillis(); 
//			int lastPercent = -1;
			boolean success = false;
			try (FileOutputStream os = new FileOutputStream(outFile)) {
				byte[] buf = new byte[16384];
				int totalWritten = 0;
				while (totalWritten<contentLength || contentLength==-1) {
					int bytesRead = is.read(buf);
					if ( bytesRead<=0 )
						break;
					os.write(buf, 0, bytesRead);
					totalWritten += bytesRead;
//					final int percent = totalWritten * 100 / contentLength;
//					long ts = System.currentTimeMillis(); 
//					if ( percent!=lastPercent && ts - lastTs > 1500 ) {
//						L.d("Download progress: " + percent + "%");
//						BackgroundThread.instance().postGUI(new Runnable() {
//							@Override
//							public void run() {
//								callback.onDownloadProgress(type, url, percent);
//							}
//						});
//					}
				}
				success = true;
			} finally {
				if ( !success ) {
					if ( outFile.exists() && outFile.isFile() ) {
						L.w("deleting unsuccessully downloaded file " + outFile);
						outFile.delete();
					}
				}
			}
			L.d("Download finished");
			BackgroundThread.instance().executeGUI(() -> callback.onDownloadEnd(type, url, outFile));
		}
		public static int findSubstring( byte[]buf, String str ) {
			for ( int i=0; i<buf.length-str.length(); i++ ) {
				boolean found = true;
				for ( int j=0; j<str.length(); j++ )
					if ( str.charAt(j)!=buf[i+j] ) {
						found = false;
						break;
					}
				if ( found )
					return i;
			}
			return -1; // not found
		}
		
		public static String encodePassword(String username, String password) {
			return Base64.encodeToString((username + ":" + password).getBytes(), Base64.NO_WRAP);
		}

		private static final long OPDS_CACHE_TTL_MS = 60 * 60 * 1000L; // 1 hour

		static class CacheMeta {
			long timestamp;
			String etag;
			String lastModified;
			String contentType;
		}

		static String sha1Hex(String input) {
			try {
				MessageDigest md = MessageDigest.getInstance("SHA-1");
				byte[] digest = md.digest(input.getBytes("UTF-8"));
				StringBuilder sb = new StringBuilder(digest.length * 2);
				for (byte b : digest) {
					sb.append(Character.forDigit((b >> 4) & 0xF, 16));
					sb.append(Character.forDigit(b & 0xF, 16));
				}
				return sb.toString();
			} catch (Exception e) {
				return Integer.toHexString(input.hashCode());
			}
		}

		private File getOpdsCacheDir() {
			return OPDSUtil.getOpdsCacheDir(coolReader);
		}

		private static byte[] readAllBytes(InputStream is) throws IOException {
			return OPDSUtil.readAllBytes(is, -1);
		}

		private CacheMeta readCacheMeta(File metaFile) {
			return OPDSUtil.readCacheMeta(metaFile);
		}

		private void writeCacheEntry(File bodyFile, File metaFile, byte[] data, CacheMeta meta) {
			OPDSUtil.writeCacheEntry(bodyFile, metaFile, data, meta);
		}

		private void writeCacheMeta(File metaFile, CacheMeta meta) {
			OPDSUtil.writeCacheMeta(metaFile, meta);
		}

		static boolean isXmlFeedContentType(String contentType) {
			if (contentType == null)
				return false;
			String lower = contentType.toLowerCase();
			return lower.startsWith("application/atom+xml")
					|| lower.startsWith("application/xml")
					|| lower.startsWith("text/xml");
		}

		public void runInternal() {
			connection = null;
			
			boolean itemsLoadedPartially = false;
			boolean loadNext = false;
			HashSet<String> visited = new HashSet<String>();

			do {
				try {
					setProgressMessage( url.toString(), -1 );
					visited.add(url.toString());
					long startTimeStamp = System.currentTimeMillis();
					boolean useCache = (expectedType == null) && (username == null || username.length() == 0);
					File cacheBodyFile = null;
					File cacheMetaFile = null;
					CacheMeta cachedMeta = null;
					if (useCache) {
						String key = sha1Hex(url.toString());
						File cacheDir = getOpdsCacheDir();
						cacheBodyFile = new File(cacheDir, key + ".body");
						cacheMetaFile = new File(cacheDir, key + ".meta");
						if (cacheBodyFile.exists()) {
							cachedMeta = readCacheMeta(cacheMetaFile);
							if (cachedMeta != null && (startTimeStamp - cachedMeta.timestamp) < OPDS_CACHE_TTL_MS) {
								try (FileInputStream fis = new FileInputStream(cacheBodyFile)) {
									byte[] cachedBytes = readAllBytes(fis);
									if (delayedProgress != null)
										delayedProgress.cancel();
									parseFeed(new ByteArrayInputStream(cachedBytes));
									itemsLoadedPartially = true;
									if (handler.docInfo.nextLink != null && handler.docInfo.nextLink.type != null
											&& handler.docInfo.nextLink.type.startsWith("application/atom+xml;profile=opds-catalog")
											&& handler.entries.size() < MAX_OPDS_ITEMS) {
										url = new URL(handler.docInfo.nextLink.href);
										loadNext = !visited.contains(url.toString());
									} else {
										loadNext = false;
									}
									partialDownloadCompleted = true;
									continue;
								} catch (Exception cacheEx) {
									L.w("OPDS cache read failed, fetching from network", cacheEx);
								}
							}
						}
					}
					if (!partialDownloadCompleted) {
						if (delayedProgress != null)
							delayedProgress.cancel();
						delayedProgress = Services.getEngine().showProgressDelayed(0, progressMessage, PROGRESS_DELAY_MILLIS, () -> cancel());
					}
					URL newURL = url;
					boolean useOrobotProxy = false;
					String host = url.getHost();
					if (host != null && host.endsWith(".onion"))
					    useOrobotProxy = true;
					String oldAddress = url.toString();
					if (oldAddress.startsWith("orobot://")) {
					    newURL = new URL("http://" + oldAddress.substring(9)); // skip orobot://
					    useOrobotProxy = true;
					    L.d("Converting url - " + oldAddress + " to " + newURL + " for using ORobot proxy");
					} else if (oldAddress.startsWith("orobots://")) {
					    newURL = new URL("https://" + oldAddress.substring(10)); // skip orobots://
					    useOrobotProxy = true;
					    L.d("Converting url - " + oldAddress + " to " + newURL + " for using ORobot proxy");
					}
					Proxy proxy = null;
					if (useOrobotProxy) {
					    proxy = new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", 8118)); // ORobot proxy running on this device
					    L.d("Using ORobot proxy: " + proxy);
					}
				    
					URLConnection conn = proxy == null ? newURL.openConnection() : newURL.openConnection(proxy);
					if ( !(conn instanceof HttpURLConnection) ) {
						onError("Only HTTP supported");
						return;
					}
					connection = (HttpURLConnection)conn;
		            connection.setRequestProperty("User-Agent", "CoolReader/3(Android)");
		            if ( referer!=null )
		            	connection.setRequestProperty("Referer", referer);
		            connection.setInstanceFollowRedirects(false);
		            if (cachedMeta != null && cacheBodyFile != null && cacheBodyFile.exists()) {
		            	if (cachedMeta.etag != null && cachedMeta.etag.length() > 0)
		            		connection.setRequestProperty("If-None-Match", cachedMeta.etag);
		            	if (cachedMeta.lastModified != null && cachedMeta.lastModified.length() > 0)
		            		connection.setRequestProperty("If-Modified-Since", cachedMeta.lastModified);
		            }
		            
	                if (username != null && username.length() > 0 && password != null && password.length() > 0) {
	                	connection.setRequestProperty("Authorization", "Basic " + encodePassword(username, password));
	                	Authenticator.setDefault(new Authenticator() {
	                	    protected PasswordAuthentication getPasswordAuthentication() {
	                	        return new PasswordAuthentication(username, password.toCharArray());
	                	    }});	            	
	                }
		            
		            connection.setAllowUserInteraction(false);
		            connection.setConnectTimeout(CONNECT_TIMEOUT);
		            connection.setReadTimeout(READ_TIMEOUT);
		            connection.setDoInput(true);
		            String fileName = null;
		            String disp = connection.getHeaderField("Content-Disposition");
		            if ( disp!=null ) {
		            	int p = disp.indexOf("filename=");
		            	if ( p>0 ) {
		            		fileName = disp.substring(p + 9);
		            	}
		            }
		            
		            int response = -1;
					
					response = connection.getResponseCode();
					if (EXTENDED_LOG) L.d("Response: " + response);
					if ( response == HttpURLConnection.HTTP_NOT_MODIFIED && cachedMeta != null && cacheBodyFile != null && cacheBodyFile.exists() ) {
						cachedMeta.timestamp = System.currentTimeMillis();
						writeCacheMeta(cacheMetaFile, cachedMeta);
						try (FileInputStream fis = new FileInputStream(cacheBodyFile)) {
							byte[] cachedBytes = readAllBytes(fis);
							if (delayedProgress != null)
								delayedProgress.cancel();
							parseFeed(new ByteArrayInputStream(cachedBytes));
							itemsLoadedPartially = true;
							if (handler.docInfo.nextLink != null && handler.docInfo.nextLink.type != null
									&& handler.docInfo.nextLink.type.startsWith("application/atom+xml;profile=opds-catalog")
									&& handler.entries.size() < MAX_OPDS_ITEMS) {
								url = new URL(handler.docInfo.nextLink.href);
								loadNext = !visited.contains(url.toString());
							} else {
								loadNext = false;
							}
							partialDownloadCompleted = true;
							continue;
						}
					}
					if ( response == 301 || response == 302 || response == 307 || response == 303 || response == 308 ) {
						// redirects
						String redirect = connection.getHeaderField("Location");
						if (null == redirect) {
							onError("Invalid redirect " + response);
							return;
						}
						url = new URL(newURL, redirect);
						if (visited.contains(url.toString())) {
							onError("Duplicate redirect " + url);
							return;
						}
						loadNext = true;
						L.d("Response " + response + ": redirect to " + url);
						continue;
					}
					if ( response != 200 ) {
						onError("Error " + response);
						return;
					}
					
					if (cancelled)
						break;
					
					String contentType = connection.getContentType();
					String contentEncoding = connection.getContentEncoding();
					int contentLen = connection.getContentLength();
					if (EXTENDED_LOG) L.d("Entity content length: " + contentLen);
					if (EXTENDED_LOG) L.d("Entity content type: " + contentType);
					if (EXTENDED_LOG) L.d("Entity content encoding: " + contentEncoding);
					setProgressMessage( url.toString(), contentLen );
					InputStream is = connection.getInputStream();
					if (delayedProgress != null)
						delayedProgress.cancel();
					is = new ProgressInputStream(is, startTimeStamp, progressMessage, contentLen, 80);
					final int MAX_CONTENT_LEN_TO_BUFFER = 256*1024;
					boolean isZip = contentType!=null && contentType.equals("application/zip");
					if ( expectedType!=null )
						contentType = expectedType;
					else if ( !isXmlFeedContentType(contentType) && contentLen>0 && contentLen<MAX_CONTENT_LEN_TO_BUFFER ) { // autodetect type
						byte[] buf = readAllBytes(is);
						is.close();
						is = new ByteArrayInputStream(buf);
						if ( findSubstring(buf, "<?xml version=")>=0 && findSubstring(buf, "<feed")>=0 )
							contentType = "application/atom+xml"; // override type
					}
					if ( isXmlFeedContentType(contentType) ) {
						if (EXTENDED_LOG) L.d("Parsing feed");
						byte[] feedBytes = readAllBytes(is);
						if (useCache && cacheBodyFile != null && cacheMetaFile != null) {
							CacheMeta newMeta = new CacheMeta();
							newMeta.timestamp = System.currentTimeMillis();
							newMeta.etag = connection.getHeaderField("ETag");
							newMeta.lastModified = connection.getHeaderField("Last-Modified");
							newMeta.contentType = contentType;
							writeCacheEntry(cacheBodyFile, cacheMetaFile, feedBytes, newMeta);
						}
						parseFeed(new ByteArrayInputStream(feedBytes));
						itemsLoadedPartially = true;
						if (handler.docInfo.nextLink!=null && handler.docInfo.nextLink.type != null && handler.docInfo.nextLink.type.startsWith("application/atom+xml;profile=opds-catalog")) {
							if (handler.entries.size() < MAX_OPDS_ITEMS) {
								url = new URL(handler.docInfo.nextLink.href);
								loadNext = !visited.contains(url.toString());
								L.d("continue with next part: " + url);
							} else {
								L.d("max item count reached: " + handler.entries.size());
								loadNext = false;
							}
						} else {
							loadNext = false;
						}
							
					} else {
						if ( fileName==null )
							fileName = defaultFileName;
						L.d("Downloading book: " + contentEncoding);
						downloadBook( contentType, url.toString(), is, contentLen, fileName, isZip );
						hideProgress();
						loadNext = false;
						itemsLoadedPartially = false;
					}
				} catch (Exception e) {
					L.e("Exception while trying to open URI " + url.toString(), e);
					hideProgress();
					if (!cancelled)
						onError("Error occured while reading OPDS catalog");
					break;
				} finally {
					if ( connection!=null )
						try {
							connection.disconnect();
						} catch ( Exception e ) {
							// ignore
						}
				}
			
				partialDownloadCompleted = true; // don't show progress
				
				if (loadNext && !cancelled) {
					// partially loaded
					if ( progressShown )
						Services.getEngine().hideProgress();
					final ArrayList<EntryInfo> entries = new ArrayList<>(handler.entries);
					BackgroundThread.instance().executeGUI(() -> {
						L.d("Parsing is partially. " + handler.entries.size() + " entries found -- updating view");
						if (!callback.onEntries(handler.docInfo, entries))
							cancel();
					});
				}
			} while (loadNext && !cancelled);
			if (delayedProgress != null)
				delayedProgress.cancel();
			hideProgress();
			if (itemsLoadedPartially && !cancelled) {
				BackgroundThread.instance().executeGUI(() -> {
					L.d("Parsing is finished successfully. " + handler.entries.size() + " entries found");
					hideProgress();
					if (!callback.onFinish(handler.docInfo, handler.entries))
						cancel();
				});
			}
		}

		public void run() {
			BackgroundThread.instance().postBackground(() -> {
				try {
					runInternal();
				} catch ( Exception e ) {
					L.e("exception while opening OPDS", e);
				}
			});
		}

		public void cancel() {
			if (!cancelled) {
				L.d("cancelling current download task");
				cancelled = true;
				hideProgress();
				if (connection != null) {
					try {
						connection.disconnect();
					} catch (Exception ignored) {
					}
				}
			}
		}

		volatile private boolean cancelled = false;
		
		private boolean progressShown = false;
		
		private boolean partialDownloadCompleted = false;
	
		public class ProgressInputStream extends InputStream {

			private static final int TIMEOUT = 1500;  
			
			private final InputStream sourceStream;
			private final int totalSize;
			private final String progressMessage;
			private long lastUpdate;
			private int lastPercent;
			private int maxPercentToStartShowingProgress;
			private int bytesRead;
			
			public ProgressInputStream( InputStream sourceStream, long startTimeStamp, String progressMessage, int totalSize, int maxPercentToStartShowingProgress ) {
				this.sourceStream = sourceStream;
				this.totalSize = totalSize;
				this.maxPercentToStartShowingProgress = maxPercentToStartShowingProgress * 100;
				this.progressMessage = progressMessage;
				this.lastUpdate = startTimeStamp;
				this.bytesRead = 0;
			}

			private void updateProgress() {
				long ts = System.currentTimeMillis();
				long delay = ts - lastUpdate;
				if ( delay > TIMEOUT ) {
					lastUpdate = ts;
					int percent = 0;
					if ( totalSize>0 ) {
						percent = bytesRead * 100 / totalSize * 100;
					}
					if ( !partialDownloadCompleted && (!progressShown || percent!=lastPercent) && (progressShown || percent<maxPercentToStartShowingProgress || delay > TIMEOUT*2 ) ) {
						Services.getEngine().showProgress(percent, progressMessage, () -> cancel());
						lastPercent = percent;
						progressShown = true;
					}
				}
					
			}
			
			@Override
			public int read() throws IOException {
				int b = sourceStream.read();
				if (b >= 0) {
					bytesRead++;
					updateProgress();
				}
				return b;
			}

			@Override
			public int read(byte[] b, int off, int len) throws IOException {
				int n = sourceStream.read(b, off, len);
				if (n > 0) {
					bytesRead += n;
					updateProgress();
				}
				return n;
			}

			@Override
			public void close() throws IOException {
				sourceStream.close();
				super.close();
			}
		}
		
	}
	private static DownloadTask currentTask;
	public static DownloadTask create(CoolReader coolReader, URL uri, String defaultFileName, String expectedType, String referer, DownloadCallback callback, String username, String password) {
		if (currentTask != null)
			currentTask.cancel();
		final DownloadTask task = new DownloadTask(coolReader, uri, defaultFileName, expectedType, referer, callback, username, password);
		currentTask = task;
		return task;
	}

	static class SubstTable {
		private final int startChar;
		private final String[] replacements;
		public SubstTable( int startChar, String[] replacements ) {
			this.startChar = startChar;
			this.replacements = replacements;
		}
		boolean isInRange( char ch ) {
			return ch>=startChar && ch<startChar + replacements.length;
		}
		String get( char ch ) {
			return (ch>=startChar && ch<startChar + replacements.length) ? replacements[ch - startChar] : "";
		}
	}
	
	public interface CoverCallback {
		void onCoverLoaded(byte[] data);
	}

	private static final ExecutorService COVER_EXECUTOR = Executors.newFixedThreadPool(2);
	private static final int MAX_COVER_BYTES = 2 * 1024 * 1024;
	private static final long COVER_CACHE_TTL_MS = 24 * 60 * 60 * 1000L; // 24 hours

	private static File getOpdsCacheDir(CoolReader coolReader) {
		File dir = new File(coolReader.getCacheDir(), "opds");
		if (!dir.exists())
			dir.mkdirs();
		return dir;
	}

	private static byte[] readAllBytes(InputStream is, int maxBytes) throws IOException {
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		byte[] buf = new byte[8192];
		int total = 0;
		int n;
		while ((n = is.read(buf)) >= 0) {
			if (n > 0) {
				total += n;
				if (maxBytes > 0 && total > maxBytes)
					throw new IOException("Response exceeds max size: " + maxBytes);
				baos.write(buf, 0, n);
			}
		}
		return baos.toByteArray();
	}

	static DownloadTask.CacheMeta readCacheMeta(File metaFile) {
		if (!metaFile.exists())
			return null;
		Properties p = new Properties();
		try (FileInputStream fis = new FileInputStream(metaFile)) {
			p.load(fis);
			DownloadTask.CacheMeta meta = new DownloadTask.CacheMeta();
			meta.timestamp = Long.parseLong(p.getProperty("timestamp", "0"));
			meta.etag = p.getProperty("etag", null);
			meta.lastModified = p.getProperty("lastModified", null);
			meta.contentType = p.getProperty("contentType", null);
			return meta;
		} catch (Exception e) {
			return null;
		}
	}

	static void writeCacheEntry(File bodyFile, File metaFile, byte[] data, DownloadTask.CacheMeta meta) {
		try (FileOutputStream fos = new FileOutputStream(bodyFile)) {
			fos.write(data);
		} catch (Exception e) {
			L.w("Failed to write OPDS cache body", e);
			return;
		}
		writeCacheMeta(metaFile, meta);
	}

	private static void writeCacheMeta(File metaFile, DownloadTask.CacheMeta meta) {
		Properties p = new Properties();
		p.setProperty("timestamp", Long.toString(meta.timestamp));
		if (meta.etag != null)
			p.setProperty("etag", meta.etag);
		if (meta.lastModified != null)
			p.setProperty("lastModified", meta.lastModified);
		if (meta.contentType != null)
			p.setProperty("contentType", meta.contentType);
		try (FileOutputStream fos = new FileOutputStream(metaFile)) {
			p.store(fos, null);
		} catch (Exception e) {
			L.w("Failed to write OPDS cache meta", e);
		}
	}

	/**
	 * Fetches an OPDS cover image using the shared transport and disk cache.
	 */
	public static void fetchCoverAsync(final CoolReader coolReader, final String coverUrl, final String referer,
			final String username, final String password, final CoverCallback callback) {
		if (coolReader == null || coverUrl == null || coverUrl.trim().isEmpty() || callback == null)
			return;
		COVER_EXECUTOR.submit(() -> {
			HttpURLConnection conn = null;
			try {
				String key = DownloadTask.sha1Hex("cover:" + coverUrl);
				File cacheDir = getOpdsCacheDir(coolReader);
				File bodyFile = new File(cacheDir, key + ".body");
				File metaFile = new File(cacheDir, key + ".meta");
				DownloadTask.CacheMeta meta = readCacheMeta(metaFile);
				long now = System.currentTimeMillis();
				if (meta != null && bodyFile.exists() && (now - meta.timestamp) < COVER_CACHE_TTL_MS) {
					try (FileInputStream fis = new FileInputStream(bodyFile)) {
						final byte[] cached = readAllBytes(fis, MAX_COVER_BYTES);
						BackgroundThread.instance().executeGUI(() -> callback.onCoverLoaded(cached));
						return;
					}
				}
				URL url = new URL(coverUrl);
				for (int redirects = 0; redirects < 5; redirects++) {
					boolean useOrobot = (url.getHost() != null && url.getHost().endsWith(".onion"))
							|| url.toString().startsWith("orobot://") || url.toString().startsWith("orobots://");
					URL target = url;
					if (url.toString().startsWith("orobot://"))
						target = new URL("http://" + url.toString().substring(9));
					else if (url.toString().startsWith("orobots://"))
						target = new URL("https://" + url.toString().substring(10));
					Proxy proxy = useOrobot ? new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", 8118)) : null;
					URLConnection raw = proxy == null ? target.openConnection() : target.openConnection(proxy);
					if (!(raw instanceof HttpURLConnection))
						return;
					conn = (HttpURLConnection) raw;
					conn.setInstanceFollowRedirects(false);
					conn.setRequestProperty("User-Agent", "CoolReader/3(Android)");
					if (referer != null)
						conn.setRequestProperty("Referer", referer);
					if (username != null && !username.isEmpty() && password != null && !password.isEmpty())
						conn.setRequestProperty("Authorization", "Basic " + DownloadTask.encodePassword(username, password));
					if (meta != null && bodyFile.exists()) {
						if (meta.etag != null && !meta.etag.isEmpty())
							conn.setRequestProperty("If-None-Match", meta.etag);
						if (meta.lastModified != null && !meta.lastModified.isEmpty())
							conn.setRequestProperty("If-Modified-Since", meta.lastModified);
					}
					conn.setConnectTimeout(CONNECT_TIMEOUT);
					conn.setReadTimeout(READ_TIMEOUT);
					int code = conn.getResponseCode();
					if (code == HttpURLConnection.HTTP_MOVED_PERM || code == HttpURLConnection.HTTP_MOVED_TEMP
							|| code == HttpURLConnection.HTTP_SEE_OTHER || code == 307 || code == 308) {
						String loc = conn.getHeaderField("Location");
						conn.disconnect();
						conn = null;
						if (loc == null)
							return;
						url = new URL(target, loc);
						continue;
					}
					if (code == HttpURLConnection.HTTP_NOT_MODIFIED && bodyFile.exists()) {
						meta.timestamp = System.currentTimeMillis();
						writeCacheMeta(metaFile, meta);
						try (FileInputStream fis = new FileInputStream(bodyFile)) {
							final byte[] cached = readAllBytes(fis, MAX_COVER_BYTES);
							BackgroundThread.instance().executeGUI(() -> callback.onCoverLoaded(cached));
							return;
						}
					}
					if (code != HttpURLConnection.HTTP_OK)
						return;
					try (InputStream is = conn.getInputStream()) {
						final byte[] data = readAllBytes(is, MAX_COVER_BYTES);
						DownloadTask.CacheMeta newMeta = new DownloadTask.CacheMeta();
						newMeta.timestamp = System.currentTimeMillis();
						newMeta.etag = conn.getHeaderField("ETag");
						newMeta.lastModified = conn.getHeaderField("Last-Modified");
						newMeta.contentType = conn.getContentType();
						writeCacheEntry(bodyFile, metaFile, data, newMeta);
						BackgroundThread.instance().executeGUI(() -> callback.onCoverLoaded(data));
						return;
					}
				}
			} catch (Exception e) {
				L.d("OPDS cover fetch failed for " + coverUrl + ": " + e.getMessage());
			} finally {
				if (conn != null)
					conn.disconnect();
			}
		});
	}

	public static final int PROGRESS_DELAY_MILLIS = 2000;
	public static final int MAX_OPDS_ITEMS = 1000;
}
