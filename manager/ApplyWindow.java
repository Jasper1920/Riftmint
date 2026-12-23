import javax.swing.*;
import java.nio.file.*;
public class ApplyWindow {
 public static void main(String[] args)throws Exception{
  UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
  var picker=new JFileChooser();picker.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
  picker.setDialogTitle("选择含 mods 的游戏实例目录（请先关闭游戏）");
  if(picker.showOpenDialog(null)!=JFileChooser.APPROVE_OPTION)return;
  var root=picker.getSelectedFile().toPath();
  picker.setFileSelectionMode(JFileChooser.FILES_ONLY);picker.setSelectedFile(null);
  picker.setDialogTitle("选择可信来源的增量 ZIP");
  if(picker.showOpenDialog(null)!=JFileChooser.APPROVE_OPTION)return;
  var zip=picker.getSelectedFile().toPath();
  try{
   PatchTool.run(root,zip,false);
   if(JOptionPane.showConfirmDialog(null,"预检通过。请确认游戏已关闭，实例与起始版本一致。\n实例 "+root+"\n补丁 "+zip+"\n将备份旧文件并应用变更，继续吗？","点金造界 · 应用增量",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
   PatchTool.run(root,zip,true);JOptionPane.showMessageDialog(null,"更新完成。旧文件已备份至实例中的 .rift-backup- 目录。");
  }catch(Exception ex){JOptionPane.showMessageDialog(null,ex.toString(),"更新未完成",JOptionPane.ERROR_MESSAGE);}
 }
}
