import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import edu.mit.csail.sdg.alloy4.Err;
import edu.mit.csail.sdg.alloy4.Pair;
import edu.mit.csail.sdg.alloy4.Pos;
import edu.mit.csail.sdg.ast.Assert;
import edu.mit.csail.sdg.ast.Attr;
import edu.mit.csail.sdg.ast.Command;
import edu.mit.csail.sdg.ast.CommandScope;
import edu.mit.csail.sdg.ast.Decl;
import edu.mit.csail.sdg.ast.Expr;
import edu.mit.csail.sdg.ast.ExprBadJoin;
import edu.mit.csail.sdg.ast.ExprBinary;
import edu.mit.csail.sdg.ast.ExprCall;
import edu.mit.csail.sdg.ast.ExprConstant;
import edu.mit.csail.sdg.ast.ExprHasName;
import edu.mit.csail.sdg.ast.ExprITE;
import edu.mit.csail.sdg.ast.ExprLet;
import edu.mit.csail.sdg.ast.ExprList;
import edu.mit.csail.sdg.ast.ExprQt;
import edu.mit.csail.sdg.ast.ExprUnary;
import edu.mit.csail.sdg.ast.ExprVar;
import edu.mit.csail.sdg.ast.Func;
import edu.mit.csail.sdg.ast.Sig;
import edu.mit.csail.sdg.parser.CompModule;
import edu.mit.csail.sdg.parser.CompUtil;
import edu.mit.csail.sdg.parser.Macro;

/**
 * Prints the untypechecked module that the Java Alloy parser builds for one
 * file, as S-expressions. The C++ parser prints the same format, and the two
 * outputs are compared line by line.
 *
 * The format is described in docs/parse-tree-format.md.
 *
 * Usage: java -cp alloy.jar:. ParseTreePrinter [--no-pos] file.als
 */
public final class ParseTreePrinter {

    private final StringBuilder out = new StringBuilder();
    private final boolean       printPositions;

    private ParseTreePrinter(boolean printPositions) {
        this.printPositions = printPositions;
    }

    public static void main(String[] args) throws Exception {
        boolean printPositions = true;
        String file = null;
        for (String a : args) {
            if (a.equals("--no-pos"))
                printPositions = false;
            else
                file = a;
        }
        if (file == null) {
            System.err.println("usage: ParseTreePrinter [--no-pos] file.als");
            System.exit(2);
        }
        String content = new String(Files.readAllBytes(Paths.get(file)), StandardCharsets.UTF_8);
        ParseTreePrinter p = new ParseTreePrinter(printPositions);
        try {
            CompModule module = CompUtil.parseOneModule(content);
            p.printModule(module);
        } catch (Err e) {
            p.out.setLength(0);
            p.out.append("(error ").append(e.getClass().getSimpleName()).append(p.pos(e.pos)).append(' ').append(quote(e.msg)).append(")\n");
        }
        System.out.print(p.out);
    }

    // ---------------------------------------------------------------- module

    private void printModule(CompModule m) throws Exception {
        out.append("(module ").append(quote((String) get(m, "moduleName"))).append(pos((Pos) get(m, "modulePos")));
        Map<String,Sig> params = cast(get(m, "params"));
        List<String> exactParams = cast(get(m, "exactParams"));
        out.append(" (params");
        for (String name : params.keySet())
            out.append(' ').append(exactParams.contains(name) ? "(exactly " + quote(name) + ")" : quote(name));
        out.append("))\n");

        for (CompModule.Open o : m.getOpens()) {
            out.append("(open ").append(quote(o.filename)).append(pos(o.pos)).append(" (alias ").append(quote(o.alias)).append(") (args");
            for (String a : o.args)
                out.append(' ').append(quote(a));
            out.append(')');
            if ((Boolean) get(o, "isPrivate"))
                out.append(" private");
            out.append(")\n");
        }

        Map<String,Sig> sigs = cast(get(m, "sigs"));
        Map<Sig,List<Decl>> fields = cast(get(m, "old2fields"));
        Map<Sig,Expr> appendedFacts = cast(get(m, "old2appendedfacts"));
        for (Sig s : sigs.values())
            printSig(s, fields.get(s), appendedFacts.get(s));

        Map<String,ArrayList<Func>> funcs = cast(get(m, "funcs"));
        for (ArrayList<Func> overloads : funcs.values())
            for (Func f : overloads)
                printFunc(f);

        Map<String,Macro> macros = cast(get(m, "macros"));
        for (Macro mac : macros.values())
            printMacro(mac);

        Map<String,Assert> asserts = cast(get(m, "asserts"));
        for (Assert a : asserts.values()) {
            out.append("(assert ").append(quote(a.label)).append(pos(a.labelPos)).append(' ');
            expr(a.expr);
            out.append(")\n");
        }

        List<Pair<String,Expr>> facts = cast(get(m, "facts"));
        for (Pair<String,Expr> f : facts) {
            out.append("(fact ").append(quote(f.a)).append(' ');
            expr(f.b);
            out.append(")\n");
        }

        for (Command c : m.getAllCommands())
            printCommand(c);
    }

    private void printSig(Sig s, List<Decl> fields, Expr appendedFact) {
        out.append("(sig ").append(quote(s.label)).append(pos(s.labelPos)).append(" (attrs");
        for (Attr a : s.attributes) {
            // WHERE only carries the position of the declaration; SUBSIG and
            // SUBSET are printed as (extends ...) and (in ...) below.
            if (a == null || a.type == Attr.AttrType.WHERE || a.type == Attr.AttrType.SUBSIG || a.type == Attr.AttrType.SUBSET)
                continue;
            out.append(' ').append(a.type.name().toLowerCase());
        }
        out.append(')');
        if (s instanceof Sig.SubsetSig) {
            Sig.SubsetSig ss = (Sig.SubsetSig) s;
            out.append(ss.exact ? " (equal" : " (in");
            for (Sig p : ss.parents)
                out.append(' ').append(quote(p.label));
            out.append(')');
        } else if (s instanceof Sig.PrimSig) {
            Sig.PrimSig ps = (Sig.PrimSig) s;
            // Only print a parent that the source names; a top-level sig has
            // parent univ and no parent reference.
            if (ps.parent != null && ps.parentRefPos != null && ps.parentRefPos != Pos.UNKNOWN)
                out.append(" (extends ").append(quote(ps.parent.label)).append(pos(ps.parentRefPos)).append(')');
        }
        out.append(" (fields");
        if (fields != null)
            for (Decl d : fields) {
                out.append(' ');
                decl(d);
            }
        out.append(')');
        if (appendedFact != null) {
            out.append(" (fact ");
            expr(appendedFact);
            out.append(')');
        }
        out.append(")\n");
    }

    private void printFunc(Func f) {
        out.append(f.isPred ? "(pred " : "(fun ").append(quote(f.label)).append(pos(f.labelPos));
        if (f.isPrivate != null)
            out.append(" private");
        out.append(" (decls");
        for (Decl d : f.decls) {
            out.append(' ');
            decl(d);
        }
        out.append(')');
        if (!f.isPred) {
            out.append(" (returns ");
            expr(f.returnDecl);
            out.append(')');
        }
        out.append(" (body ");
        expr(f.getBody());
        out.append("))\n");
    }

    private void printMacro(Macro m) throws Exception {
        out.append("(macro ").append(quote(m.name)).append(pos(m.namePos)).append(" (params");
        List<ExprVar> params = cast(get(m, "params"));
        for (ExprVar v : params)
            out.append(' ').append(quote(v.label));
        out.append(") (body ");
        expr(m.body);
        out.append("))\n");
    }

    private void printCommand(Command c) {
        out.append(c.check ? "(check " : "(run ").append(quote(c.label)).append(pos(c.pos));
        out.append(" (target ");
        expr(c.nameExpr);
        out.append(") (formula ");
        expr(c.formula);
        out.append(")");
        out.append(" (overall ").append(c.overall).append(')');
        out.append(" (bitwidth ").append(c.bitwidth).append(')');
        out.append(" (seq ").append(c.maxseq).append(')');
        out.append(" (steps ").append(c.minprefix).append(' ').append(c.maxprefix).append(')');
        out.append(" (expects ").append(c.expects).append(')');
        out.append(" (scopes");
        for (CommandScope sc : c.scope) {
            out.append(" (scope ").append(quote(sc.sig.label)).append(pos(sc.pos));
            if (sc.isExact)
                out.append(" exactly");
            out.append(' ').append(sc.startingScope).append(' ').append(sc.endingScope).append(' ').append(sc.increment).append(')');
        }
        out.append(')');
        if (c.parent != null)
            out.append(" (follows ").append(quote(c.parent.label)).append(')');
        out.append(")\n");
    }

    // ---------------------------------------------------------- expressions

    private void decl(Decl d) {
        out.append("(decl");
        if (d.isPrivate != null)
            out.append(" private");
        if (d.disjoint != null)
            out.append(" disj");
        if (d.disjoint2 != null)
            out.append(" disj2");
        if (d.isVar != null)
            out.append(" var");
        out.append(" (names");
        for (ExprHasName n : d.names)
            out.append(' ').append(quote(n.label)).append(pos(n.pos));
        out.append(") ");
        expr(d.expr);
        out.append(')');
    }

    private void expr(Expr e) {
        if (e == null) {
            out.append("nil");
            return;
        }
        if (e instanceof ExprVar) {
            ExprVar v = (ExprVar) e;
            out.append("(var ").append(quote(v.label)).append(pos(v.pos)).append(')');
        } else if (e instanceof ExprConstant) {
            ExprConstant c = (ExprConstant) e;
            out.append("(const ").append(c.op.name()).append(pos(c.pos));
            if (c.op == ExprConstant.Op.NUMBER)
                out.append(' ').append(c.num);
            else if (c.op == ExprConstant.Op.STRING)
                out.append(' ').append(quote(c.string));
            out.append(')');
        } else if (e instanceof ExprUnary) {
            ExprUnary u = (ExprUnary) e;
            out.append("(unary ").append(u.op.name()).append(pos(u.pos)).append(' ');
            expr(u.sub);
            out.append(')');
        } else if (e instanceof ExprBinary) {
            ExprBinary b = (ExprBinary) e;
            out.append("(binary ").append(b.op.name()).append(pos(b.pos)).append(' ');
            expr(b.left);
            out.append(' ');
            expr(b.right);
            out.append(')');
        } else if (e instanceof ExprBadJoin) {
            ExprBadJoin j = (ExprBadJoin) e;
            out.append("(join").append(pos(j.pos)).append(' ');
            expr(j.left);
            out.append(' ');
            expr(j.right);
            out.append(')');
        } else if (e instanceof ExprList) {
            ExprList l = (ExprList) e;
            out.append("(list ").append(l.op.name()).append(pos(l.pos));
            for (Expr a : l.args) {
                out.append(' ');
                expr(a);
            }
            out.append(')');
        } else if (e instanceof ExprQt) {
            ExprQt q = (ExprQt) e;
            out.append("(quant ").append(q.op.name()).append(pos(q.pos)).append(" (decls");
            for (Decl d : q.decls) {
                out.append(' ');
                decl(d);
            }
            out.append(") ");
            expr(q.sub);
            out.append(')');
        } else if (e instanceof ExprLet) {
            ExprLet l = (ExprLet) e;
            out.append("(let").append(pos(l.pos)).append(' ').append(quote(l.var.label)).append(pos(l.var.pos)).append(' ');
            expr(l.expr);
            out.append(' ');
            expr(l.sub);
            out.append(')');
        } else if (e instanceof ExprITE) {
            ExprITE i = (ExprITE) e;
            out.append("(ite").append(pos(i.pos)).append(' ');
            expr(i.cond);
            out.append(' ');
            expr(i.left);
            out.append(' ');
            expr(i.right);
            out.append(')');
        } else if (e instanceof ExprCall) {
            ExprCall c = (ExprCall) e;
            out.append("(call ").append(quote(c.fun.label)).append(pos(c.pos));
            for (Expr a : c.args) {
                out.append(' ');
                expr(a);
            }
            out.append(')');
        } else if (e instanceof Sig.Field) {
            out.append("(field ").append(quote(((Sig.Field) e).label)).append(pos(e.pos)).append(')');
        } else if (e instanceof Sig) {
            out.append("(sigref ").append(quote(((Sig) e).label)).append(pos(e.pos)).append(')');
        } else if (e instanceof Macro) {
            out.append("(macroref ").append(quote(((Macro) e).name)).append(pos(e.pos)).append(')');
        } else {
            out.append("(unknown ").append(e.getClass().getSimpleName()).append(pos(e.pos)).append(' ').append(quote(e.toString())).append(')');
        }
    }

    // --------------------------------------------------------------- helpers

    private String pos(Pos p) {
        if (!printPositions || p == null || p == Pos.UNKNOWN)
            return "";
        return " @" + p.y + ":" + p.x;
    }

    private static String quote(String s) {
        if (s == null)
            return "nil";
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' :
                    b.append("\\\"");
                    break;
                case '\\' :
                    b.append("\\\\");
                    break;
                case '\n' :
                    b.append("\\n");
                    break;
                case '\t' :
                    b.append("\\t");
                    break;
                default :
                    b.append(c);
            }
        }
        return b.append('"').toString();
    }

    private static Object get(Object target, String fieldName) throws Exception {
        Class< ? > c = target.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(fieldName);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException ex) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(fieldName);
    }

    @SuppressWarnings("unchecked" )
    private static <T> T cast(Object o) {
        return (T) o;
    }
}
