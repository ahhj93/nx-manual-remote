package io.github.ahhj93.nxmanualremote.cam;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

/** What is needed of XML, whatever the prefixes of the names. */
final class Xml {
    private Xml() {
    }

    static Element parse(String text) throws IOException {
        int start = text.indexOf('<');
        String s = start < 0 ? text : text.substring(start);
        try {
            return read(s);
        } catch (Exception e) {
            try {
                // a name with a lone "&"
                return read(s.replaceAll("&(?!#?\\w+;)", "&amp;"));
            } catch (Exception e2) {
                throw new IOException("bad XML: " + e2.getMessage());
            }
        }
    }

    private static Element read(String s) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setExpandEntityReferences(false);
        return f.newDocumentBuilder().parse(new InputSource(new StringReader(s))).getDocumentElement();
    }

    static String name(Node n) {
        String s = n.getNodeName();
        return s.substring(s.indexOf(':') + 1);
    }

    static List<Element> children(Node n) {
        List<Element> all = new ArrayList<Element>();
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) {
            if (c instanceof Element) {
                all.add((Element) c);
            }
        }
        return all;
    }

    /** The direct child of this name, or null. */
    static Element child(Node n, String name) {
        for (Element c : children(n)) {
            if (name(c).equals(name)) {
                return c;
            }
        }
        return null;
    }

    /** Every element of this name, at any depth. */
    static List<Element> all(Node n, String name) {
        List<Element> found = new ArrayList<Element>();
        collect(n, name, found);
        return found;
    }

    private static void collect(Node n, String name, List<Element> found) {
        for (Element c : children(n)) {
            if (name(c).equals(name)) {
                found.add(c);
            }
            collect(c, name, found);
        }
    }

    /** Text of the direct child, "" when it is not there. */
    static String text(Node n, String name) {
        Element c = child(n, name);
        return c == null ? "" : text(c);
    }

    static String text(Node n) {
        String s = n.getTextContent();
        return s == null ? "" : s.trim();
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
