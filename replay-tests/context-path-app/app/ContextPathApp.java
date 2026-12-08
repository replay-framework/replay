import play.server.Starter;

public class ContextPathApp {
  public static void main(String[] args) {
    int port = Starter.start("prod");

    System.out.println("Try: http://localhost:" + port + "/myapp/v2/");
    System.out.println("Try: http://localhost:" + port + "/myapp/v2/files/hello.txt");
    System.out.println();
  }
}
