package com.sunshine.yunji.content.identity.infrastructure;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunshine.yunji.content.shared.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
@Component
public class WechatGateway {
 public record Identity(String appId,String openid){}
 private final String appId,secret;private final ObjectMapper mapper;
 private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
 public WechatGateway(ObjectMapper mapper,@Value("${yunji.wechat.app-id:}") String appId,@Value("${yunji.wechat.secret:}") String secret){this.mapper=mapper;this.appId=appId;this.secret=secret;}
 @SuppressWarnings("unchecked") public Identity exchange(String code,String suppliedApp){
  BusinessException.require(!appId.isBlank()&&!secret.isBlank(),503,"微信应用凭据尚未配置");BusinessException.require(appId.equals(suppliedApp),422,"微信应用ID不匹配");Db.text(code,100);
  try{String query="appid="+URLEncoder.encode(appId,java.nio.charset.StandardCharsets.UTF_8)+"&secret="+URLEncoder.encode(secret,java.nio.charset.StandardCharsets.UTF_8)+"&js_code="+URLEncoder.encode(code,java.nio.charset.StandardCharsets.UTF_8)+"&grant_type=authorization_code";
   var response=http.send(HttpRequest.newBuilder(URI.create("https://api.weixin.qq.com/sns/jscode2session?"+query)).timeout(Duration.ofSeconds(10)).GET().build(),HttpResponse.BodyHandlers.ofString());
   BusinessException.require(response.statusCode()==200&&response.body().length()<10000,503,"微信身份通道暂时不可用");Map<String,Object> body=mapper.readValue(response.body(),Map.class);
   BusinessException.require(body.get("openid") instanceof String&&(!body.containsKey("errcode")||Db.number(body.get("errcode"))==0),401,"微信登录码无效或已过期");return new Identity(appId,body.get("openid").toString());
  }catch(BusinessException e){throw e;}catch(InterruptedException e){Thread.currentThread().interrupt();throw new BusinessException(503,"微信身份请求被中断");}catch(Exception e){throw new BusinessException(503,"微信身份通道暂时不可用");}
 }
}
