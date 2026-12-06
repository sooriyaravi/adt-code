package com.arrowdatatech.adt_production_report.job.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** Shared server-side validation for printed page labels. Counts remain numeric. */
public final class ProductionPageLabels {
    private ProductionPageLabels() {}
    private record Label(String sequence,int n) {}
    private static final Pattern DIGITS=Pattern.compile("^(.*?)([0-9]+)$");
    private static final Pattern PREFIX=Pattern.compile("^(?:[A-Za-z]+[-_.]?|[A-Za-z0-9]+(?:[-_.][A-Za-z0-9]+)*[-_.])$");
    private static final Pattern LETTER=Pattern.compile("^([0-9]*?)([A-Za-z])$");
    private static final Pattern SPACED=Pattern.compile("^(.+?)\\s+[-–]\\s+(.+)$");
    private static final Pattern LEGACY=Pattern.compile("^([0-9]+)\\s*[-–]\\s*([0-9]+)$");
    private static final int[] ROMAN_VALUES={1000,900,500,400,100,90,50,40,10,9,5,4,1};
    private static final String[] ROMAN_SYMBOLS={"M","CM","D","CD","C","XC","L","XL","X","IX","V","IV","I"};
    private static String roman(int n) {StringBuilder s=new StringBuilder();for(int i=0;i<ROMAN_VALUES.length;i++)while(n>=ROMAN_VALUES[i]){s.append(ROMAN_SYMBOLS[i]);n-=ROMAN_VALUES[i];}return s.toString();}
    private static int value(char c) {return switch(c){case 'I'->1;case 'V'->5;case 'X'->10;case 'L'->50;case 'C'->100;case 'D'->500;case 'M'->1000;default->0;};}
    private static List<Label> options(String raw) {
        List<Label> result=new ArrayList<>();if(raw==null||raw.isEmpty()||raw.length()>48||!raw.equals(raw.trim()))return result;
        var m=DIGITS.matcher(raw);
        if(m.matches()&&(m.group(1).isEmpty()||PREFIX.matcher(m.group(1)).matches())){
            try{int n=Integer.parseInt(m.group(2));if(n>0)result.add(new Label("number:"+m.group(1),n));}catch(NumberFormatException ignored){}return result;
        }
        if(raw.matches("(?:[IVXLCDM]+|[ivxlcdm]+)")){
            String upper=raw.toUpperCase(Locale.ROOT);int n=0;for(int i=0;i<upper.length();i++){int v=value(upper.charAt(i));n+=i+1<upper.length()&&v<value(upper.charAt(i+1))?-v:v;}
            if(n>0&&n<=3999&&roman(n).equals(upper))result.add(new Label("roman:"+(raw.equals(upper)?"U":"L"),n));
        }
        m=LETTER.matcher(raw);if(m.matches()){
            char c=m.group(2).charAt(0);boolean upper=Character.isUpperCase(c);
            result.add(new Label("letter:"+m.group(1)+":"+(upper?"U":"L"),c-(upper?'A':'a')+1));
        }
        return result;
    }
    /** Roman wins if both endpoints are valid Roman numerals; otherwise a common letter sequence may match. */
    public static Integer[] ordinals(String start,String end) {
        var a=options(start);var b=options(end);
        if(start==null&&end==null)return new Integer[]{null,null};
        if(start==null)return b.isEmpty()?null:new Integer[]{null,b.get(0).n()};
        if(end==null)return a.isEmpty()?null:new Integer[]{a.get(0).n(),null};
        for(Label x:a)for(Label y:b)if(x.sequence().equals(y.sequence()))return new Integer[]{x.n(),y.n()};
        return null;
    }
    public static boolean valid(String start,String end,Integer a,Integer b,Integer total) {return valid(start,end,a,b,total,false);}
    public static boolean valid(String start,String end,Integer a,Integer b,Integer total,boolean printedOffset) {
        var p=ordinals(start,end);if(p==null||!Objects.equals(a,p[0])||!Objects.equals(b,p[1]))return false;
        if(a!=null&&b!=null&&b<a)return false;
        if(total!=null&&total>0){
            if(!printedOffset&&a!=null&&start.matches("[0-9]+")&&a>total)return false;
            if(!printedOffset&&b!=null&&end.matches("[0-9]+")&&b>total)return false;
            if(a!=null&&b!=null&&(long)b-a+1>total)return false;
        }
        return true;
    }
    public static String[] splitRange(String range){
        String raw=Objects.toString(range,"").trim();var m=SPACED.matcher(raw);
        if(!m.matches()){m=LEGACY.matcher(raw);if(!m.matches())return new String[]{null,null};}
        return new String[]{m.group(1).trim(),m.group(2).trim()};
    }
}
