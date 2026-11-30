package zw.co.lawnlink.butcherypos;

import android.app.Activity;
import android.app.AlertDialog;
import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.pm.PackageManager;
import android.os.Build;
import android.print.PrintManager;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PageRange;
import android.print.pdf.PrintedPdfDocument;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.graphics.Paint;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.RectF;
import java.io.InputStream;
import java.io.IOException;
import android.graphics.Typeface;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.UUID;
import java.text.Normalizer;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.webkit.*;
import android.widget.Toast;
import android.view.View;
import android.view.WindowInsets;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private WebView web;
    private ValueCallback<Uri[]> picker;
    private String pendingExport;
    private String pendingBluetooth;
    private String pendingBluetoothQr;
    private int pendingBluetoothWidth=58;
    private boolean pendingPrinterChoice;
    private static final String PRINTER_PREF = "printer_mac";
    private boolean printingBluetooth;
    private static final int BLUETOOTH_PERMISSION = 43;
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final int PICK = 41, SAVE = 42;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(0xfff7f8f4);
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            web.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false); s.setAllowContentAccess(true);
        s.setAllowFileAccessFromFileURLs(false); s.setAllowUniversalAccessFromFileURLs(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !"file:///android_asset/index.html".equals(request.getUrl().toString());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return !"file:///android_asset/index.html".equals(url);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (picker != null) picker.onReceiveValue(null);
                picker = cb;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("*/*");
                try { startActivityForResult(i, PICK); } catch (Exception e) { picker.onReceiveValue(null); picker = null; }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "NativePOS");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }
    private class Bridge {
        @JavascriptInterface public String fiscalIdentity() { return new FiscalSetup(MainActivity.this).engineIdentity(); }
        @JavascriptInterface public String fiscalRequest(String request) { return new FiscalSetup(MainActivity.this).engineRequest(request); }
        @JavascriptInterface public String fiscalSign(String data) { return new FiscalSetup(MainActivity.this).engineSign(data); }
        @JavascriptInterface public String fiscalStorage(String op,String key,String value) { return new FiscalSetup(MainActivity.this).engineStorage(op,key,value); }
        @JavascriptInterface public void openFiscalSetup() { runOnUiThread(() -> new FiscalSetup(MainActivity.this).show()); }

        @JavascriptInterface public String hashPin(String pin,String salt) {
            if(pin==null||salt==null||!pin.matches("[0-9]{6,10}")||!salt.matches("[a-f0-9]{32}"))return "";
            try {byte[] raw=new byte[16];for(int i=0;i<16;i++)raw[i]=(byte)Integer.parseInt(salt.substring(i*2,i*2+2),16);javax.crypto.spec.PBEKeySpec spec=new javax.crypto.spec.PBEKeySpec(pin.toCharArray(),raw,120000,256);byte[] digest=javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();spec.clearPassword();StringBuilder out=new StringBuilder();for(byte v:digest)out.append(String.format(java.util.Locale.ROOT,"%02x",v&255));return out.toString();}catch(Exception e){return "";}
        }
        @JavascriptInterface public void saveFile(String name, String mime, String data) {
            runOnUiThread(() -> {
                if (pendingExport != null) { Toast.makeText(MainActivity.this,"Finish the current export first",Toast.LENGTH_SHORT).show(); return; }
                pendingExport = data;
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE); i.setType(mime); i.putExtra(Intent.EXTRA_TITLE,name);
                try { startActivityForResult(i,SAVE); } catch (Exception e) { pendingExport=null; Toast.makeText(MainActivity.this,"Could not open file saver",Toast.LENGTH_LONG).show(); }
            });
        }
        @JavascriptInterface public void choosePrinter() { runOnUiThread(() -> selectBluetoothPrinter(null,true,58,null)); }
        @JavascriptInterface public void printBluetooth(String text, int width) {
            runOnUiThread(() -> {
                if (validReceipt(text)) selectBluetoothPrinter(text,false,width==80?80:58,null);
            });
        }
        @JavascriptInterface public String fiscalQrPng(String data) {
            if(!validQr(data))return "";
            Bitmap qr=null;
            try {
                qr=qrBitmap(data,264);
                java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
                qr.compress(Bitmap.CompressFormat.PNG,100,out);
                return android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP);
            } catch(Exception e){return "";} finally{if(qr!=null)qr.recycle();}
        }
        @JavascriptInterface public void printFiscalBluetooth(String text,int width,String qr) {
            runOnUiThread(()->{if(!validReceipt(text))return;if(!validQr(qr)){message("Invalid or missing fiscal verification URL");return;}selectBluetoothPrinter(text,false,width==80?80:58,qr);});
        }
        @JavascriptInterface public void printFiscalPdf(String text,int width,String qr) {
            runOnUiThread(()->{if(!validReceipt(text))return;if(!validQr(qr)){message("Invalid or missing fiscal verification URL");return;}
                try{
                    PrintManager pm=(PrintManager)getSystemService(PRINT_SERVICE);
                    if(pm==null)throw new IllegalStateException("Print service unavailable");
                    pm.print("Lawnlink TEST fiscal invoice",new ReceiptPrintAdapter(text,width==80?80:58,qr),new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).setColorMode(PrintAttributes.COLOR_MODE_MONOCHROME).build());
                }catch(Exception e){message("Could not open fiscal receipt printing.");}
            });
        }
        @JavascriptInterface public void printReceipt(String text, int width) {
            runOnUiThread(() -> {
                if (!validReceipt(text)) return;
                try {
                    PrintManager pm = (PrintManager)getSystemService(PRINT_SERVICE);
                    if (pm == null) throw new IllegalStateException("Print service unavailable");
                    pm.print("Lawnlink receipt", new ReceiptPrintAdapter(text, width == 80 ? 80 : 58,null),
                        new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).setColorMode(PrintAttributes.COLOR_MODE_MONOCHROME).build());
                } catch (Exception e) { message("Could not open Android printing. Check your print service."); }
            });
        }
        @JavascriptInterface public void shareReceipt(String data) {
            runOnUiThread(() -> { Intent i=new Intent(Intent.ACTION_SEND); i.setType("text/plain"); i.putExtra(Intent.EXTRA_TEXT,data); startActivity(Intent.createChooser(i,"Share receipt")); });
        }
    }
    private void message(String text) { Toast.makeText(this,text,Toast.LENGTH_LONG).show(); }
    private boolean validReceipt(String text) {
        if (text == null || text.isEmpty() || text.length() > 100000) { message("Receipt is empty or too long"); return false; }
        return true;
    }
    private void selectBluetoothPrinter(String text, boolean chooseOnly, int width,String qr) {
        if (printingBluetooth) { message("A receipt is already being sent"); return; }
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            if (pendingBluetooth != null || pendingPrinterChoice) { message("Bluetooth permission is pending"); return; }
            pendingBluetooth = text; pendingBluetoothQr=qr; pendingPrinterChoice=chooseOnly; pendingBluetoothWidth=width;
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},BLUETOOTH_PERMISSION);
            return;
        }
        try {
            BluetoothManager manager = (BluetoothManager)getSystemService(BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) { message("Turn on Bluetooth and pair your receipt printer in Android settings."); return; }
            ArrayList<BluetoothDevice> devices = new ArrayList<>(adapter.getBondedDevices());
            if (devices.isEmpty()) { message("No paired devices. Pair your receipt printer in Android Bluetooth settings first."); return; }
            if(!chooseOnly){String saved=getPreferences(MODE_PRIVATE).getString(PRINTER_PREF,"");for(BluetoothDevice device:devices){if(saved.equals(device.getAddress())){sendBluetooth(device,text,width,qr);return;}}}
            String[] names = new String[devices.size()];
            for(int i=0;i<devices.size();i++) { BluetoothDevice device=devices.get(i); names[i]=(device.getName()==null?"Paired device":device.getName())+" ("+device.getAddress()+")"; }
            new AlertDialog.Builder(this).setTitle("Select ESC/POS receipt printer")
                .setItems(names,(dialog,which)->{BluetoothDevice device=devices.get(which);getPreferences(MODE_PRIVATE).edit().putString(PRINTER_PREF,device.getAddress()).apply();if(chooseOnly)message("Receipt printer selected. Use Test receipt to verify.");else sendBluetooth(device,text,width,qr);})
                .setNegativeButton("Cancel",null).show();
        } catch (Exception e) { message("Could not access paired Bluetooth devices. Check permissions."); }
    }
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode,permissions,results);
        if (requestCode == BLUETOOTH_PERMISSION) {
            String text=pendingBluetooth,qr=pendingBluetoothQr; boolean choose=pendingPrinterChoice; pendingBluetooth=null; pendingBluetoothQr=null; pendingPrinterChoice=false;
            if (results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED && (text!=null||choose)) selectBluetoothPrinter(text,choose,pendingBluetoothWidth,qr);
            else message("Bluetooth permission is needed to print directly.");
        }
    }
    private void sendBluetooth(BluetoothDevice device,String text,int width,String qr) {
        if (printingBluetooth) return;
        printingBluetooth=true;
        message("Sending receipt to printer...");
        new Thread(()->{
            String result;
            try(BluetoothSocket socket=device.createRfcommSocketToServiceRecord(SPP)) {
                socket.connect();
                OutputStream out=socket.getOutputStream();
                // Strip printer command characters and use plain ASCII for broad ESC/POS compatibility.
                String safe=Normalizer.normalize(text,Normalizer.Form.NFKD).replaceAll("\\p{M}","").replaceAll("[^\\x20-\\x7E\\n]","?");
                out.write(new byte[]{0x1b,0x40,0x1b,0x21,0x00,0x1b,0x61,0x00});
                writeThermalLogo(out,width);
                out.write(new byte[]{0x1b,0x61,0x00});
                out.write(safe.getBytes(StandardCharsets.US_ASCII));
                if(qr!=null){out.write(new byte[]{10,10});writeThermalQr(out,qr,width);}
                out.write(new byte[]{10,10,10,10}); out.flush();
                Thread.sleep(350);
                result="Receipt sent. Check the printed copy.";
            } catch(Exception e) { result="Printer connection or send failed. Check pairing, power and printer compatibility before retrying."; }
            final String status=result;
            runOnUiThread(()->{printingBluetooth=false;message(status);});
        }).start();
    }
    private boolean validQr(String url) {
        return url!=null && url.length()<=240 && url.matches("https://fdmstest\\.zimra\\.co\\.zw/[0-9a-fA-F]+");
    }
    private Bitmap qrBitmap(String url,int size)throws Exception {
        if(!validQr(url))throw new IllegalArgumentException("Invalid sandbox verification URL");
        java.util.Map<com.google.zxing.EncodeHintType,Object> hints=new java.util.EnumMap<>(com.google.zxing.EncodeHintType.class);
        hints.put(com.google.zxing.EncodeHintType.ERROR_CORRECTION,com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M);
        hints.put(com.google.zxing.EncodeHintType.MARGIN,4);
        com.google.zxing.common.BitMatrix matrix=new com.google.zxing.qrcode.QRCodeWriter().encode(url,com.google.zxing.BarcodeFormat.QR_CODE,size,size,hints);
        int w=matrix.getWidth(),h=matrix.getHeight();int[] pixels=new int[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)pixels[y*w+x]=matrix.get(x,y)?android.graphics.Color.BLACK:android.graphics.Color.WHITE;
        return Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);
    }
    private void writeThermalQr(OutputStream out,String data,int paperWidth)throws Exception {
        Bitmap qr=qrBitmap(data,paperWidth==80?288:240);
        try{
            int rowBytes=(qr.getWidth()+7)/8;
            out.write(new byte[]{0x1b,0x61,0x01});
            byte[] row=new byte[rowBytes];
            for(int y0=0;y0<qr.getHeight();y0+=24){
                int rows=Math.min(24,qr.getHeight()-y0);
                out.write(new byte[]{0x1d,0x76,0x30,0x00,(byte)(rowBytes&255),(byte)(rowBytes>>8),(byte)(rows&255),(byte)(rows>>8)});
                for(int y=y0;y<y0+rows;y++){
                    java.util.Arrays.fill(row,(byte)0);
                    for(int x=0;x<qr.getWidth();x++)if(qr.getPixel(x,y)==android.graphics.Color.BLACK)row[x/8]|=(byte)(0x80>>(x%8));
                    out.write(row);
                }
                out.flush();Thread.sleep(35);
            }
            out.write(new byte[]{10,0x1b,0x61,0x00});
        }finally{qr.recycle();}
    }
    private Bitmap receiptLogo() throws IOException {
        try(InputStream stream=getAssets().open("receipt-logo.png")){
            Bitmap b=BitmapFactory.decodeStream(stream);
            if(b==null)throw new IOException("Receipt logo could not be decoded");
            return b;
        }
    }
    // GS v 0 raster image, centered, monochrome, one bit per pixel.
    private void writeThermalLogo(OutputStream out,int paperWidth) throws IOException, InterruptedException {
        Bitmap original=receiptLogo(),scaled=null;
        try {
            int width=paperWidth==80?480:360;
            int height=Math.max(1,Math.round(original.getHeight()*(width/(float)original.getWidth())));
            scaled=Bitmap.createScaledBitmap(original,width,height,true);
            int rowBytes=(width+7)/8;
            out.write(new byte[]{0x1b,0x61,0x01});
            byte[] row=new byte[rowBytes];
            // Small bands are friendlier to inexpensive printers with limited buffers.
            for(int y0=0;y0<height;y0+=24){
                int rows=Math.min(24,height-y0);
                out.write(new byte[]{0x1d,0x76,0x30,0x00,(byte)(rowBytes&255),(byte)(rowBytes>>8),(byte)(rows&255),(byte)(rows>>8)});
                for(int y=y0;y<y0+rows;y++){
                    java.util.Arrays.fill(row,(byte)0);
                    for(int x=0;x<width;x++){
                        int c=scaled.getPixel(x,y);
                        int lum=(77*android.graphics.Color.red(c)+150*android.graphics.Color.green(c)+29*android.graphics.Color.blue(c))>>8;
                        if(android.graphics.Color.alpha(c)>127 && lum<170)row[x/8]|=(byte)(0x80>>(x%8));
                    }
                    out.write(row);
                }
                out.flush();
                Thread.sleep(35);
            }
            out.write(10);
        } finally {
            if(scaled!=null && scaled!=original)scaled.recycle();
            original.recycle();
        }
    }
    private class ReceiptPrintAdapter extends PrintDocumentAdapter {
        private final String[] lines;
        private final int rollWidth;
        private final String qr;
        private float qrSize;
        private PrintAttributes attrs;
        private int pages=0, linesPerPage=0;
        private float fontSize, lineHeight, logoWidth, logoHeight;
        ReceiptPrintAdapter(String text,int width,String qr) { lines=text.split("\\n",-1); rollWidth=width; this.qr=qr; }
        @Override public void onLayout(PrintAttributes oldAttrs, PrintAttributes newAttrs, CancellationSignal signal, LayoutResultCallback callback, Bundle extras) {
            if(signal.isCanceled()){callback.onLayoutCancelled();return;}
            attrs=newAttrs;
            PrintedPdfDocument doc=null;
            try {
                doc=new PrintedPdfDocument(MainActivity.this,attrs);
                android.graphics.Rect area=doc.getPageContentRect();
                // Fit the monospaced receipt within both the printable page and requested roll width.
                int columns=rollWidth==80?48:32;
                Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setTypeface(Typeface.MONOSPACE);p.setTextSize(10);
                float maxWidth=Math.min(area.width(),rollWidth*72f/25.4f-12);
                fontSize=Math.min(10f,maxWidth/(p.measureText("M")/10f*columns));
                if(fontSize<=0) throw new IllegalArgumentException("Invalid page size");
                lineHeight=fontSize*1.35f;
                Bitmap logo=receiptLogo();
                try {logoWidth=maxWidth;logoHeight=logoWidth*logo.getHeight()/logo.getWidth();} finally {logo.recycle();}
                qrSize=qr==null?0:Math.min(maxWidth,110f);
                float available=area.height()-logoHeight-16-(qr==null?0:qrSize+10);
                if(available<lineHeight)throw new IllegalArgumentException("Page is too short for receipt and QR");
                linesPerPage=(int)(available/lineHeight);
                pages=(lines.length+linesPerPage-1)/linesPerPage;
                PrintDocumentInfo info=new PrintDocumentInfo.Builder("Lawnlink-receipt.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build();
                callback.onLayoutFinished(info,!newAttrs.equals(oldAttrs));
            } catch(Exception e){callback.onLayoutFailed("Unable to lay out receipt");}
            finally {if(doc!=null)doc.close();}
        }
        @Override public void onWrite(PageRange[] ranges, ParcelFileDescriptor destination, CancellationSignal signal, WriteResultCallback callback) {
            if(signal.isCanceled()){callback.onWriteCancelled();return;}
            PrintedPdfDocument doc=null;
            try(FileOutputStream out=new FileOutputStream(destination.getFileDescriptor())) {
                doc=new PrintedPdfDocument(MainActivity.this,attrs);
                ArrayList<PageRange> written=new ArrayList<>();
                Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setTypeface(Typeface.MONOSPACE);p.setTextSize(fontSize);p.setColor(android.graphics.Color.BLACK);
                for(int i=0;i<pages;i++) {
                    if(signal.isCanceled()){callback.onWriteCancelled();return;}
                    boolean include=false; for(PageRange range:ranges) if(i >= range.getStart() && i <= range.getEnd()){include=true;break;}
                    if(!include)continue;
                    android.graphics.pdf.PdfDocument.Page page=doc.startPage(i);
                    android.graphics.Rect area=page.getInfo().getContentRect();
                    Bitmap logo=receiptLogo();
                    try {
                        float left=area.left+(area.width()-logoWidth)/2;
                        page.getCanvas().drawBitmap(logo,null,new RectF(left,area.top+2,left+logoWidth,area.top+2+logoHeight),new Paint(Paint.FILTER_BITMAP_FLAG));
                    } finally {logo.recycle();}
                    float left=area.left+(area.width()-logoWidth)/2;
                    float y=area.top+logoHeight+10-p.ascent();
                    for(int j=i*linesPerPage;j<Math.min(lines.length,(i+1)*linesPerPage);j++) {page.getCanvas().drawText(lines[j],left,y,p);y+=lineHeight;}
                    if(qr!=null&&i==pages-1){
                        Bitmap bitmap=qrBitmap(qr,264);
                        try{
                            float x=left+(logoWidth-qrSize)/2,top=y+4;
                            if(top+qrSize>area.bottom)throw new IOException("QR would be clipped");
                            page.getCanvas().drawBitmap(bitmap,null,new RectF(x,top,x+qrSize,top+qrSize),new Paint());
                        }finally{bitmap.recycle();}
                    }
                    doc.finishPage(page);written.add(new PageRange(i,i));
                }
                doc.writeTo(out); callback.onWriteFinished(written.toArray(new PageRange[0]));
            }catch(Exception e){callback.onWriteFailed("Unable to write receipt");}
            finally {if(doc!=null)doc.close();}
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==PICK && picker!=null){ picker.onReceiveValue(result==RESULT_OK && data!=null && data.getData()!=null ? new Uri[]{data.getData()}:null); picker=null; }
        if(request==SAVE){
            if(result==RESULT_OK && data!=null && data.getData()!=null && pendingExport!=null){
                try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                    if(out==null) throw new Exception("No output stream"); out.write(pendingExport.getBytes(StandardCharsets.UTF_8));
                    Toast.makeText(this,"File saved",Toast.LENGTH_SHORT).show();
                }catch(Exception e){Toast.makeText(this,"Export failed",Toast.LENGTH_LONG).show();}
            }
            pendingExport=null;
        }
    }
}
