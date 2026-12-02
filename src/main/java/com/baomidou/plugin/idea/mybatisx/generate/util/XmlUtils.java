package com.baomidou.plugin.idea.mybatisx.generate.util;

import com.baomidou.plugin.idea.mybatisx.generate.dto.TemplateSettingDTO;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Stack;

/**
 * 通过xml读取/写入元数据配置
 */
public class XmlUtils {

    public static Map<String, TemplateSettingDTO> loadTemplatesByFile(InputStream inputStream) throws IOException {
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            SAXParser saxParser = factory.newSAXParser();
            SAXDemoHandel dh = new SAXDemoHandel();
            saxParser.parse(inputStream, dh);
            return dh.map;
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("读取配置文件出错", e);
        }
    }

    public static String writeTemplates(List<TemplateSettingDTO> dtos) {
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            DocumentBuilder builder = dbf.newDocumentBuilder();
            Document doc = builder.newDocument();
            Element root = doc.createElement("templates");
            doc.appendChild(root);
            for (TemplateSettingDTO dto : dtos) {
                Element template = doc.createElement("template");
                root.appendChild(template);
                appendProperty(doc, template, "configName", dto.getConfigName());
                appendProperty(doc, template, "configFile", dto.getConfigFile());
                appendProperty(doc, template, "fileName", dto.getFileName());
                appendProperty(doc, template, "suffix", dto.getSuffix());
                appendProperty(doc, template, "packageName", dto.getPackageName());
                appendProperty(doc, template, "encoding", dto.getEncoding());
                appendProperty(doc, template, "basePath", dto.getBasePath());
            }
            Transformer transformer = TransformerFactory.newInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "4");
            StringWriter sw = new StringWriter();
            transformer.transform(new DOMSource(doc), new StreamResult(sw));
            return "<?xml version=\"1.0\" encoding=\"utf-8\" ?>\n" + sw.toString().trim() + "\n";
        } catch (Exception e) {
            throw new RuntimeException("写入 .meta.xml 失败", e);
        }
    }

    private static void appendProperty(Document doc, Element parent, String name, String value) {
        if (value == null || value.isEmpty()) return;
        Element prop = doc.createElement("property");
        prop.setAttribute("name", name);
        prop.setAttribute("value", value);
        parent.appendChild(prop);
    }


    static class SAXDemoHandel extends DefaultHandler {
        final Stack<Object> objects = new Stack<>();
        final Map<String, TemplateSettingDTO> map = new HashMap<>();

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attributes) throws SAXException {
            super.startElement(uri, localName, qName, attributes);
            if (qName.equals("template")) {
                objects.push(new TemplateSettingDTO());
            } else if (qName.equals("property")) {
                TemplateSettingDTO peek = (TemplateSettingDTO) objects.peek();
                String name = attributes.getValue("name");
                String value = attributes.getValue("value");
                switch (name) {
                    case "configName" -> peek.setConfigName(value);
                    case "configFile" -> peek.setConfigFile(value);
                    case "fileName" -> peek.setFileName(value);
                    case "suffix" -> peek.setSuffix(value);
                    case "packageName" -> peek.setPackageName(value);
                    case "encoding" -> peek.setEncoding(value);
                    case "basePath" -> peek.setBasePath(value);
                }
            }
        }

        @Override
        public void endElement(String uri, String localName, String qName) throws SAXException {
            if (qName.equals("template")) {
                TemplateSettingDTO templateSettingDTO = (TemplateSettingDTO) objects.pop();
                map.put(templateSettingDTO.getConfigFile(), templateSettingDTO);
            }

        }
    }
}
