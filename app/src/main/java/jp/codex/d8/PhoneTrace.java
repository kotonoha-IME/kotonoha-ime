package jp.codex.d8;
public final class PhoneTrace {
 public record Token(int generation,int probe,String request) {}
 public static Token token(long a,long b){return null;} public static void bind(Token x){} public static void unbind(){}
 public static void stop(){}
 public static long tick(){return 0;} public static void elapsed(String s,long n){} public static void measure(String s,double v){}
 public static void point(String s){} public static void event(Token t,String s){} public static void ui(String s){}
 private PhoneTrace(){}
}
