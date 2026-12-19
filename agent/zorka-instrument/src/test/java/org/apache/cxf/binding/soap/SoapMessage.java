package org.apache.cxf.binding.soap;

import java.util.HashMap;

/** Stand-in for CXF's {@code SoapMessage}: {@code CxfModule} recognizes the message kind by this class name. */
public class SoapMessage extends HashMap<String, Object> {
}
