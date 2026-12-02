/*
 * The MIT License
 *
 * Copyright 2014, 2015, 2016 Rui Martinho (rmartinho@gmail.com), António Braz (antoniocbraz@gmail.com)
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package org.poreid.config;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/**
 * Leitura do ficheiro de configuração com a API DOM do JDK.
 * Substitui o JAXB (javax.xml.bind), removido do Java a partir da versão 11.
 * @author POReID
 */
final class ConfigurationLoader {

    private ConfigurationLoader() {
    }

    static Configuration load(URL xml, URL xsd) throws IOException, SAXException, ParserConfigurationException {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        if (null != xsd) {
            Schema schema = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI).newSchema(xsd);
            dbf.setSchema(schema);
        }
        DocumentBuilder db = dbf.newDocumentBuilder();
        db.setErrorHandler(new ErrorHandler() {
            @Override
            public void warning(SAXParseException exception) {
            }

            @Override
            public void error(SAXParseException exception) throws SAXException {
                throw exception;
            }

            @Override
            public void fatalError(SAXParseException exception) throws SAXException {
                throw exception;
            }
        });

        Document doc;
        try (InputStream in = xml.openStream()) {
            doc = db.parse(in, xml.toExternalForm());
        }
        return parse(doc.getDocumentElement());
    }

    private static Configuration parse(Element root) {
        Configuration config = new Configuration();

        /* poreid-supported-smartcards */
        HashMap<String, POReIDSupportedSmartCardProperties> cards = new HashMap<>();
        Element supported = child(root, "poreid-supported-smartcards");
        for (Element sc : children(supported, "smartcard")) {
            Element props = child(sc, "properties");
            POReIDSupportedSmartCardProperties p = new POReIDSupportedSmartCardProperties();
            p.setImplementingClass(text(props, "implementing-class"));
            p.setCacheEnabled(bool(props, "cache-enabled", false));
            p.setValidity(integer(props, "validity", 0));
            cards.put(text(sc, "atr").toUpperCase(Locale.ROOT), p);
        }
        config.setSupportedSmartCards(cards);

        /* smartcard-pinpad-readers */
        SmartCardPinPadReaders readers = new SmartCardPinPadReaders();
        Element pinpad = child(root, "smartcard-pinpad-readers");
        HashMap<String, String> aliases = new HashMap<>();
        for (Element aliasOf : children(child(pinpad, "aliases"), "alias-of")) {
            String id = aliasOf.getAttribute("unique-id");
            for (Element alias : children(aliasOf, "alias")) {
                aliases.put(alias.getTextContent().trim(), id);
            }
        }
        readers.setAliases(aliases);

        HashMap<String, SmartCardReaderProperties> readerMap = new HashMap<>();
        for (Element reader : children(child(pinpad, "smartcard-readers"), "smartcard-reader")) {
            Element props = child(reader, "properties");
            SmartCardReaderProperties rp = new SmartCardReaderProperties();
            rp.setImplementingClass(text(props, "implementing-class"));

            HashMap<String, OsSupportedOperations> oses = new HashMap<>();
            for (Element os : children(child(props, "supported-oses"), "os")) {
                Element supports = child(os, "supports");
                OsSupportedOperations ops = new OsSupportedOperations();
                ops.setVerify(bool(supports, "verify", false));
                ops.setModify(bool(supports, "modify", false));
                ops.setInject(bool(supports, "inject", false));
                oses.put(OsType.fromValue(text(os, "os-name")).value(), ops);
            }
            rp.setSupportedOses(oses);

            HashMap<String, SmartCardSupportedOperations> scs = new HashMap<>();
            for (Element sc : children(child(props, "supported-smartcards"), "smartcard")) {
                Element scProps = child(sc, "properties");
                SmartCardSupportedOperations ops = new SmartCardSupportedOperations();
                ops.setVerify(bool(scProps, "verify", false));
                ops.setModify(bool(scProps, "modify", false));
                scs.put(text(sc, "implementing-class"), ops);
            }
            rp.setSupportedSmartCards(scs);
            readerMap.put(text(reader, "unique-id"), rp);
        }
        readers.setSmartCardReaders(readerMap);
        config.setSmartCardPinPadReaders(readers);

        /* default-locale */
        Element locale = child(root, "default-locale");
        if (null != locale) {
            config.setLocale(new Locale(locale.getAttribute("language"), locale.getAttribute("country")));
        } else {
            config.setLocale(new Locale("pt", "PT"));
        }

        /* allow-external-pin-caching */
        Element pinCache = child(root, "allow-external-pin-caching");
        config.setExternalPinCache(null != pinCache && Boolean.parseBoolean(pinCache.getAttribute("status").trim()));

        /* timed-interaction */
        TimedInteraction ti = new TimedInteraction();
        Element timed = child(root, "timed-interaction");
        ti.setEnabled(bool(timed, "enabled", false));
        ti.setPeriod(integer(timed, "period", 0));
        config.setTimedInteraction(ti);

        /* cache-threshold */
        config.setcacheThreshold(integer(root, "cache-threshold", 0));

        return config;
    }

    private static List<Element> children(Element parent, String localName) {
        List<Element> list = new ArrayList<>();
        if (null == parent) {
            return list;
        }
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node n = nodes.item(i);
            if (n.getNodeType() == Node.ELEMENT_NODE && localName.equals(n.getLocalName())) {
                list.add((Element) n);
            }
        }
        return list;
    }

    private static Element child(Element parent, String localName) {
        List<Element> list = children(parent, localName);
        return list.isEmpty() ? null : list.get(0);
    }

    private static String text(Element parent, String localName) {
        Element e = child(parent, localName);
        return null == e ? null : e.getTextContent().trim();
    }

    private static boolean bool(Element parent, String localName, boolean defaultValue) {
        String v = text(parent, localName);
        return null == v ? defaultValue : Boolean.parseBoolean(v);
    }

    private static int integer(Element parent, String localName, int defaultValue) {
        String v = text(parent, localName);
        if (null == v || v.isEmpty()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }
}
