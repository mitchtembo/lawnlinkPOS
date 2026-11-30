package zw.co.lawnlink.butcherypos;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.InputType;
import android.util.Base64;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLEngine;
import javax.security.auth.x500.X500Principal;
import java.net.URL;
import java.net.Socket;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Sandbox-only enrollment. No receipt submission and no production host. */
final class FiscalSetup {
    private static final String HOST = "https://fdmsapitest.zimra.co.zw";
    private static final String PREF = "fdms-test-enrollment";
    private static final Object LOCK = new Object();
    private static boolean busy;
    private final Activity activity;
    private final SharedPreferences prefs;
    FiscalSetup(Activity a) {
        activity=a; prefs=a.getSharedPreferences(PREF,0);
    }
    void show() {
        if(busy){message("Registration or status check in progress.");return;}
        if(prefs.contains("certificate")){
            new AlertDialog.Builder(activity).setTitle("FDMS TEST device")
              .setMessage("Device "+prefs.getString("id","")+" has a local test certificate. Check FDMS configuration and connection. Do not uninstall this app or clear its data.")
              .setPositiveButton("Check connection",(x,y)->check())
              .setNegativeButton("Close",null).show();return;
        }
        if(prefs.getBoolean("pending",false)){
            message("A previous registration may have reached FDMS but its certificate was not saved. Do not retry or delete the key. Check the test portal/device status and arrange activation recovery or reset with ZIMRA before retrying.");return;
        }
        LinearLayout fields=new LinearLayout(activity); fields.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(20*activity.getResources().getDisplayMetrics().density);
        fields.setPadding(p,p,p,p);
        TextView warning=new TextView(activity);warning.setText("TEST ENVIRONMENT ONLY. Enter the exact details shown in the FDMS test portal. Activation key is used once and is never saved. Keep this test app installed after activation.");fields.addView(warning);
        EditText id=input(fields,"Device ID","",InputType.TYPE_CLASS_NUMBER);
        EditText serial=input(fields,"Device serial number","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        EditText model=input(fields,"Device model name","Virtual Server",InputType.TYPE_CLASS_TEXT);
        EditText version=input(fields,"Device model version","v1",InputType.TYPE_CLASS_TEXT);
        EditText code=input(fields,"Activation key","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        ScrollView scroll=new ScrollView(activity);scroll.addView(fields);
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("Activate ZIMRA test device").setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Activate",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String i=id.getText().toString().trim(),s=serial.getText().toString().trim(),m=model.getText().toString().trim(),ver=version.getText().toString().trim(),k=code.getText().toString().trim();
            if(!i.matches("[1-9][0-9]{0,9}")||!s.matches("[A-Za-z0-9_-]{1,40}")||!m.matches("[A-Za-z0-9 ._-]{1,60}")||!ver.matches("[A-Za-z0-9 ._-]{1,30}")||!k.matches("[A-Za-z0-9]{8}")){
                warning.setText("Check the device ID, serial, exact model/version and eight-character activation key.");return;
            }
            code.setText("");dialog.dismiss();
            launch("Activating test device",()->register(i,s,m,ver,k));
        });
    }
    private EditText input(LinearLayout layout,String label,String initial,int type){
        TextView name=new TextView(activity);name.setText(label);layout.addView(name);
        EditText e=new EditText(activity);e.setSingleLine(true);e.setInputType(type);e.setText(initial);e.setSaveEnabled(false);layout.addView(e);return e;
    }
    private void message(String text){if(!activity.isFinishing())new AlertDialog.Builder(activity).setTitle("ZIMRA FDMS · TEST").setMessage(text).setPositiveButton("OK",null).show();}
    private interface Job { String run() throws Exception; }
    private void launch(String title,Job job){
        synchronized(LOCK){if(busy)return;busy=true;}
        AlertDialog progress=new AlertDialog.Builder(activity).setTitle(title).setMessage("Connecting securely to the ZIMRA test system…").setCancelable(false).create();progress.show();
        new Thread(()->{
            String result;
            try{result=job.run();}
            catch(FdmsRefusal e){result=e.getMessage();}
            catch(Exception e){result="Request not completed ("+e.getClass().getSimpleName()+"). Check connectivity and device status. If registration is pending, do not retry until ZIMRA confirms its outcome.";}
            final String output=result;
            activity.runOnUiThread(()->{synchronized(LOCK){busy=false;}if(!activity.isFinishing()){progress.dismiss();message(output);}});
        },"fdms-test").start();
    }
    private void check(){launch("Checking test device",()->readConfig());}
    private KeyStore keys()throws Exception{KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);return ks;}
    private static String alias(String id){return "lawnlink-fdms-test-"+id;}
    private void ensureKey(String id,String serial)throws Exception{
        KeyStore ks=keys();if(ks.containsAlias(alias(id)))return;
        KeyPairGenerator generator=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,"AndroidKeyStore");
        generator.initialize(new KeyGenParameterSpec.Builder(alias(id),KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
            .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_NONE)
            .setCertificateSubject(new X500Principal("CN="+cn(id,serial))).build());
        generator.generateKeyPair();
    }
    private static String cn(String id,String serial){return "ZIMRA-"+serial+"-"+String.format(Locale.US,"%010d",Long.parseLong(id));}
    private static byte[] join(byte[]... parts)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();for(byte[] part:parts)out.write(part);return out.toByteArray();}
    private static byte[] der(int tag,byte[] value)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();out.write(tag);
        int n=value.length;
        if(n<128)out.write(n);else{int count=0;for(int x=n;x!=0;x>>>=8)count++;out.write(128|count);for(int i=count-1;i>=0;i--)out.write((n>>>(8*i))&255);}
        out.write(value);return out.toByteArray();
    }
    private static byte[] seq(byte[]... p)throws IOException{return der(0x30,join(p));}
    private String csr(String id,String serial)throws Exception{
        KeyStore ks=keys();PrivateKey privateKey=(PrivateKey)ks.getKey(alias(id),null);
        byte[] subject=new X500Principal("CN="+cn(id,serial)).getEncoded();
        byte[] info=seq(new byte[]{2,1,0},subject,ks.getCertificate(alias(id)).getPublicKey().getEncoded(),new byte[]{(byte)0xa0,0});
        Signature sig=Signature.getInstance("SHA256withECDSA");sig.initSign(privateKey);sig.update(info);
        byte[] oid=new byte[]{6,8,42,(byte)0x86,72,(byte)0xce,61,4,3,2};
        byte[] request=seq(info,seq(oid),der(3,join(new byte[]{0},sig.sign())));
        String b64=Base64.encodeToString(request,Base64.NO_WRAP);
        StringBuilder pem=new StringBuilder("-----BEGIN CERTIFICATE REQUEST-----\n");
        for(int i=0;i<b64.length();i+=64)pem.append(b64.substring(i,Math.min(i+64,b64.length()))).append('\n');
        return pem.append("-----END CERTIFICATE REQUEST-----\n").toString();
    }
    private X509Certificate[] certificates(String pem)throws Exception{
        Collection<? extends java.security.cert.Certificate> all=CertificateFactory.getInstance("X.509").generateCertificates(new ByteArrayInputStream(pem.getBytes(StandardCharsets.US_ASCII)));
        if(all.isEmpty())throw new GeneralSecurityException("Missing certificate");
        X509Certificate[] chain=all.toArray(new X509Certificate[0]);return chain;
    }
    private void commit(SharedPreferences.Editor e)throws IOException{if(!e.commit())throw new IOException("Unable to persist enrollment state");}
    private String register(String id,String serial,String model,String version,String activation)throws Exception{
        if(prefs.contains("certificate")||prefs.getBoolean("pending",false))throw new IllegalStateException("Already enrolled or pending");
        ensureKey(id,serial);String request=csr(id,serial);
        commit(prefs.edit().putString("id",id).putString("serial",serial).putString("model",model).putString("version",version).putBoolean("pending",true));
        JSONObject body=new JSONObject().put("certificateRequest",request).put("activationKey",activation);
        JSONObject response;
        try{response=call("POST","/Public/v1/"+id+"/RegisterDevice",model,version,body,null);}
        catch(FdmsRefusal refusal){if(refusal.status==400||refusal.status==401||refusal.status==403||refusal.status==404||refusal.status==422)commit(prefs.edit().putBoolean("pending",false));throw refusal;}
        String pem=response.getString("certificate");
        X509Certificate[] chain=certificates(pem);
        if(!Arrays.equals(chain[0].getPublicKey().getEncoded(),keys().getCertificate(alias(id)).getPublicKey().getEncoded()))throw new GeneralSecurityException("Certificate key mismatch");
        // Persist the issued certificate before any follow-up request; never store activation key.
        commit(prefs.edit().putString("certificate",pem).putBoolean("pending",false));
        try{return "Test device activated.\n\n"+readConfig();}
        catch(Exception e){return "Test device activated and certificate saved. Configuration check failed ("+e.getClass().getSimpleName()+"). Open setup and select Check connection; do not register again.";}
    }
    private String readConfig()throws Exception{
        String id=prefs.getString("id",""),model=prefs.getString("model",""),version=prefs.getString("version","");
        X509Certificate[] chain=certificates(prefs.getString("certificate",""));chain[0].checkValidity();
        PrivateKey pk=(PrivateKey)keys().getKey(alias(id),null);
        if(pk==null||!Arrays.equals(chain[0].getPublicKey().getEncoded(),keys().getCertificate(alias(id)).getPublicKey().getEncoded()))throw new GeneralSecurityException("Device key unavailable");
        SSLContext context=SSLContext.getInstance("TLS");context.init(new KeyManager[]{new DeviceKeyManager(pk,chain)},null,new SecureRandom());
        JSONObject config=call("GET","/Device/v1/"+id+"/GetConfig",model,version,null,context);
        JSONObject status=call("GET","/Device/v1/"+id+"/GetStatus",model,version,null,context);
        JSONArray taxes=config.optJSONArray("applicableTaxes");
        StringBuilder out=new StringBuilder("Connection: successful (TEST)\nDevice ID: ").append(id)
            .append("\nTaxpayer: ").append(config.optString("taxPayerName","Not returned"))
            .append("\nBranch: ").append(config.optString("deviceBranchName","Not returned"))
            .append("\nMode: ").append(config.optString("deviceOperatingMode","Unknown"))
            .append("\nFiscal day: ").append(status.optString("fiscalDayStatus","Unknown"))
            .append("\nCertificate valid until: ").append(config.optString("certificateValidTill",chain[0].getNotAfter().toString()));
        out.append("\n\nFDMS applicable taxes (not product classifications):");
        if(taxes!=null)for(int i=0;i<Math.min(taxes.length(),30);i++){JSONObject t=taxes.optJSONObject(i);if(t!=null)out.append("\n").append(t.optInt("taxID")).append(" · ").append(t.optString("taxName")).append(" · ").append(t.isNull("taxPercent")?"exempt":t.optString("taxPercent")+"%");}
        out.append("\n\nFor sandbox transactions use Fiscal day & test receipt in Settings.");return out.toString();
    }
    private static final class FdmsRefusal extends Exception{
        final int status;FdmsRefusal(int status,String code){super("FDMS TEST returned HTTP "+status+(code.isEmpty()?"":" ("+code+")")+". Check portal details before retrying.");this.status=status;}
    }
    private JSONObject call(String method,String path,String model,String version,JSONObject body,SSLContext context)throws Exception{
        HttpsURLConnection conn=(HttpsURLConnection)new URL(HOST+path).openConnection();
        try{
            conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(30000);conn.setReadTimeout(30000);conn.setRequestMethod(method);
            if(context!=null)conn.setSSLSocketFactory(context.getSocketFactory());
            conn.setRequestProperty("Accept","application/json");conn.setRequestProperty("DeviceModelName",model);conn.setRequestProperty("DeviceModelVersion",version);
            if(body!=null){byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);conn.setRequestProperty("Content-Type","application/json");conn.setDoOutput(true);conn.setFixedLengthStreamingMode(bytes.length);try(OutputStream stream=conn.getOutputStream()){stream.write(bytes);}}
            int status=conn.getResponseCode();InputStream input=status>=200&&status<300?conn.getInputStream():conn.getErrorStream();
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();
            if(input!=null)try(InputStream stream=input){byte[] bytes=new byte[4096];int n;while((n=stream.read(bytes))!=-1){if(buffer.size()+n>1024*1024)throw new IOException("Response too large");buffer.write(bytes,0,n);}}
            String text=buffer.toString("UTF-8");
            if(status<200||status>=300){String code="";try{code=new JSONObject(text).optString("errorCode","");}catch(Exception ignored){}if(!code.matches("[A-Za-z0-9_-]{0,60}"))code="";throw new FdmsRefusal(status,code);}
            return new JSONObject(text);
        }finally{conn.disconnect();}
    }

    // Only the bundled WebView engine may call these; no arbitrary host or path.
    private SharedPreferences enginePrefs(){return activity.getSharedPreferences("fdms-test-engine-"+prefs.getString("id","none"),0);}
    private JSONObject identity()throws Exception{
        if(!prefs.contains("certificate")||prefs.getBoolean("pending",false))throw new IllegalStateException("Activate test device first");
        return new JSONObject().put("deviceId",Long.parseLong(prefs.getString("id",""))).put("serialNumber",prefs.getString("serial","")).put("modelName",prefs.getString("model","")).put("modelVersion",prefs.getString("version",""));
    }
    private String resultError(Exception e){try{return new JSONObject().put("error",e.getClass().getSimpleName()).toString();}catch(Exception ignored){return "{\"error\":\"NativeError\"}";}}
    String engineIdentity(){try{return new JSONObject().put("value",identity()).toString();}catch(Exception e){return resultError(e);}}
    String engineSign(String data){try{
        String id=identity().getString("deviceId");
        byte[] bytes=Base64.decode(data,Base64.DEFAULT);if(bytes.length>1024*1024)throw new IOException("Input too large");
        Signature sig=Signature.getInstance("SHA256withECDSA");sig.initSign((PrivateKey)keys().getKey(alias(id),null));sig.update(bytes);
        return new JSONObject().put("value",Base64.encodeToString(sig.sign(),Base64.NO_WRAP)).toString();
    }catch(Exception e){return resultError(e);}}
    String engineStorage(String op,String key,String value){try{
        identity();
        if(!key.matches("(day-state|pending-submit|last-receipt-global-no|lab-intent|lab-record|lab-day-action|lab-response|pos-intent|pos-record)"))throw new SecurityException("Unknown storage key");
        SharedPreferences store=enginePrefs();
        if("get".equals(op))return new JSONObject().put("value",store.contains(key)?store.getString(key,""):JSONObject.NULL).toString();
        if("set".equals(op)){if(value.length()>2*1024*1024)throw new IOException("State too large");commit(store.edit().putString(key,value));}
        else if("delete".equals(op))commit(store.edit().remove(key));else throw new SecurityException("Unknown operation");
        return new JSONObject().put("value",true).toString();
    }catch(Exception e){return resultError(e);}}
    String engineRequest(String request){try{
        JSONObject identity=identity(),r=new JSONObject(request);
        String id=identity.getString("deviceId"),method=r.getString("method"),url=r.getString("url");
        String prefix=HOST+"/Device/v1/"+id+"/";
        if(!url.startsWith(prefix))throw new SecurityException("Not a test device endpoint");
        String endpoint=url.substring(prefix.length());
        boolean get="GET".equals(method)&&(endpoint.equals("GetStatus")||endpoint.equals("GetConfig"));
        boolean post="POST".equals(method)&&(endpoint.equals("OpenDay")||endpoint.equals("SubmitReceipt")||endpoint.equals("CloseDay"));
        if(!get&&!post)throw new SecurityException("Unsupported endpoint");
        X509Certificate[] chain=certificates(prefs.getString("certificate",""));chain[0].checkValidity();
        PrivateKey pk=(PrivateKey)keys().getKey(alias(id),null);
        if(pk==null||!Arrays.equals(chain[0].getPublicKey().getEncoded(),keys().getCertificate(alias(id)).getPublicKey().getEncoded()))throw new GeneralSecurityException("Device key unavailable");
        SSLContext ctx=SSLContext.getInstance("TLS");ctx.init(new KeyManager[]{new DeviceKeyManager(pk,chain)},null,new SecureRandom());
        HttpsURLConnection conn=(HttpsURLConnection)new URL(url).openConnection();
        try{
            conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(30000);conn.setReadTimeout(30000);conn.setRequestMethod(method);conn.setSSLSocketFactory(ctx.getSocketFactory());
            conn.setRequestProperty("Accept","application/json");conn.setRequestProperty("DeviceModelName",identity.getString("modelName"));conn.setRequestProperty("DeviceModelVersion",identity.getString("modelVersion"));
            if(post){String body=r.getString("body");byte[] bytes=body.getBytes(StandardCharsets.UTF_8);if(bytes.length>1024*1024)throw new IOException("Request too large");conn.setRequestProperty("Content-Type","application/json");conn.setDoOutput(true);conn.setFixedLengthStreamingMode(bytes.length);try(OutputStream out=conn.getOutputStream()){out.write(bytes);}}
            int status=conn.getResponseCode();InputStream input=status>=200&&status<300?conn.getInputStream():conn.getErrorStream();
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();
            if(input!=null)try(InputStream stream=input){byte[] bytes=new byte[4096];int n;while((n=stream.read(bytes))!=-1){if(buffer.size()+n>1024*1024)throw new IOException("Response too large");buffer.write(bytes,0,n);}}
            String text=buffer.toString("UTF-8");JSONObject headers=new JSONObject();
            for(String name:new String[]{"Date","OperationID"}){String val=conn.getHeaderField(name);if(val!=null)headers.put(name.toLowerCase(Locale.ROOT),val);}
            JSONObject response=new JSONObject().put("status",status).put("headers",headers).put("text",text);
            // Record successful submit response durably before returning to JS.
            if(endpoint.equals("SubmitReceipt")&&status>=200&&status<300){
                JSONObject receipt=new JSONObject(r.getString("body")).getJSONObject("receipt");
                commit(enginePrefs().edit().putString("lab-response",new JSONObject().put("receipt",receipt).put("response",new JSONObject(text)).toString()));
            }
            return new JSONObject().put("value",response).toString();
        }finally{conn.disconnect();}
    }catch(Exception e){return resultError(e);}}

    private static final class DeviceKeyManager extends X509ExtendedKeyManager {
        private final PrivateKey key;private final X509Certificate[] certs;DeviceKeyManager(PrivateKey k,X509Certificate[] c){key=k;certs=c.clone();}
        private boolean ec(String type){return type!=null&&(type.equalsIgnoreCase("EC")||type.startsWith("EC_"));}
        public String[] getClientAliases(String type,Principal[] issuers){return ec(type)?new String[]{"device"}:null;}
        public String chooseClientAlias(String[] types,Principal[] issuers,Socket socket){if(types!=null)for(String type:types)if(ec(type))return "device";return null;}
        public String chooseEngineClientAlias(String[] types,Principal[] issuers,SSLEngine engine){return chooseClientAlias(types,issuers,null);}
        public String[] getServerAliases(String type,Principal[] issuers){return null;}
        public String chooseServerAlias(String type,Principal[] issuers,Socket socket){return null;}
        public X509Certificate[] getCertificateChain(String alias){return "device".equals(alias)?certs.clone():null;}
        public PrivateKey getPrivateKey(String alias){return "device".equals(alias)?key:null;}
    }
}
