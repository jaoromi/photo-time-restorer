package com.phototime.restorer;
import java.time.*;
public class TimeMathTest {
 public static void main(String[] args) {
  LocalDateTime recorded=TimeMath.exif("2000:02:29 23:59:59","500");
  LocalDateTime actual=LocalDateTime.parse("2002-03-01T10:00:00");
  long ms=TimeMath.offset(recorded,actual);
  check(TimeMath.correct(recorded,ms).equals(actual),"anchor roundtrip");
  check(TimeMath.correct(recorded.plusDays(1),ms).equals(actual.plusDays(1)),"interval preserved");
  check(TimeMath.correct(recorded,-1000).equals(recorded.minusSeconds(1)),"negative");
  check(recorded.getNano()==500000000,"subsecond");
  check(!TimeMath.matches("Camera A","Camera A",actual,LocalDate.parse("2000-01-01"),LocalDate.parse("2000-12-31")),"normal date excluded");
  check(!TimeMath.matches("Camera B","Camera A",recorded,LocalDate.parse("2000-01-01"),LocalDate.parse("2000-12-31")),"wrong model excluded");
  check(TimeMath.matches("Camera A","Camera A",recorded,LocalDate.parse("2000-01-01"),LocalDate.parse("2000-12-31")),"match");
  System.out.println("7 checks passed");
 }
 static void check(boolean x,String n){if(!x)throw new AssertionError(n);}
}
