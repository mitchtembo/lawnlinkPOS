package zw.co.lawnlink.butcherypos;
import com.facebook.react.ReactPackage;
import com.facebook.react.bridge.*;
import com.facebook.react.uimanager.ViewManager;
import java.util.*;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
public class PosPackage implements ReactPackage {
 public List<NativeModule> createNativeModules(ReactApplicationContext context){return Collections.singletonList(new PosModule(context));}
 public List<ViewManager> createViewManagers(ReactApplicationContext context){return Collections.emptyList();}
}
class PosModule extends ReactContextBaseJavaModule {
 private final AtomicFile file;
 PosModule(ReactApplicationContext c){super(c);file=new AtomicFile(new File(c.getFilesDir(),"standard-pos.json"));}
 @Override public String getName(){return "PosNative";}
 private MainActivity activity(){if(!(getCurrentActivity() instanceof MainActivity))throw new IllegalStateException("No active POS screen");return (MainActivity)getCurrentActivity();}
 @ReactMethod public synchronized void readDb(Promise p){try{p.resolve(new String(file.readFully(),StandardCharsets.UTF_8));}catch(FileNotFoundException e){p.resolve(null);}catch(Exception e){p.reject("READ",e);}}
 @ReactMethod public synchronized void writeDb(String value,Promise p){
  FileOutputStream out=null;
  try{byte[] bytes=value.getBytes(StandardCharsets.UTF_8);if(bytes.length>15*1024*1024)throw new IOException("Database exceeds 15 MB");new org.json.JSONObject(value);out=file.startWrite();out.write(bytes);file.finishWrite(out);p.resolve(true);}
  catch(Exception e){if(out!=null)file.failWrite(out);p.reject("WRITE",e);}
 }
 @ReactMethod public void salt(Promise p){byte[] b=new byte[16];new java.security.SecureRandom().nextBytes(b);StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(Locale.ROOT,"%02x",v&255));p.resolve(s.toString());}
 @ReactMethod public void hashPin(String pin,String salt,Promise p){try{String result=activity().bridge().hashPin(pin,salt);if(result.isEmpty())throw new IllegalArgumentException("Invalid PIN");p.resolve(result);}catch(Exception e){p.reject("PIN",e);}}
 @ReactMethod public void pickFile(Promise p){try{activity().pickNative(p);}catch(Exception e){p.reject("PICK",e);}}
 @ReactMethod public void saveFile(String name,String mime,String data){activity().bridge().saveFile(name,mime,data);}
 @ReactMethod public void choosePrinter(){activity().bridge().choosePrinter();}
 @ReactMethod public void printBluetooth(String text,int width){activity().bridge().printBluetooth(text,width);}
 @ReactMethod public void printReceipt(String text,int width){activity().bridge().printReceipt(text,width);}
 @ReactMethod public void shareReceipt(String text){activity().bridge().shareReceipt(text);}
}
