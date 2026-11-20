package pt.glsmanagement.platform.billing;
import java.util.Locale;
import java.util.regex.Pattern;
final class PostalCodeMatcher {
    private PostalCodeMatcher() {}
    static boolean matches(String pattern,String postalCode){
        if(pattern==null||postalCode==null)return false;
        String p=normalize(pattern),code=normalize(postalCode);
        if(p.isEmpty()||code.isEmpty())return false;
        // A # in a numeric template represents exactly one digit. Restrict the
        // syntax to a numeric prefix followed by #s so other legacy patterns
        // retain their previous literal meaning.
        if(p.matches("[0-9]+#+")) {
            int first=p.indexOf('#');
            return code.matches(Pattern.quote(p.substring(0,first))+"[0-9]{"+(p.length()-first)+"}");
        }
        if(p.contains("*"))return code.matches(java.util.Arrays.stream(p.split("\\*",-1)).map(Pattern::quote).collect(java.util.stream.Collectors.joining(".*")));
        // Zones commonly store the first four digits of Portuguese postal codes.
        return p.equals(code)||(p.matches("[0-9]{4}")&&code.matches("[0-9]{7}")&&code.startsWith(p));
    }
    private static String normalize(String value){return value.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]","");}
}
