grammar HimDSL;

program
    : (importStatement | structDef | enumDef | declaration | functionDef)* EOF
    ;

importStatement
    : IMPORT importPath ';'
    ;

importPath
    : importSegment ('.' importSegment)* ('.' '*')?
    ;

// 允许包名段出现与 Bukkit 相关的关键字（如 com.player.Xxx / org.world.Yyy）
importSegment
    : IDENTIFIER
    | PLAYER | WORLD | SERVER | BOSS | HAVEVAR | VAR
    ;

enumDef
    : ENUM IDENTIFIER '{' enumMember (',' enumMember)* ','? '}' ';'
    ;

enumMember
    : IDENTIFIER
    ;

structDef
    : 'struct' IDENTIFIER typeParams? ('extends' type (',' type)*)? '{' structMember* '}' ';'
    ;

typeParams
    : '<' typeParam (',' typeParam)* '>'
    ;

typeParam
    : IDENTIFIER ('extends' type)?
    ;

structMember
    : type fieldName ';'                                        # StructFieldMember
    | STATIC? returnType IDENTIFIER '(' paramList? ')' block    # StructMethodMember
    | IDENTIFIER '(' paramList? ')' block                       # StructCtorMember
    | '~' IDENTIFIER '(' ')' block                              # StructDtorMember
    | block                                                     # StructInitMember
    ;

memberName
    : IDENTIFIER
    | PLAYER | WORLD | SERVER | BOSS | HAVEVAR | VAR
    | INT | LONG | FLOAT | DOUBLE | BOOL | STRING_TYPE | CHAR_TYPE | VOID
    | IF | ELSE | FOR | WHILE | DO | RETURN
    | TRUE | FALSE | NULL
    | IMPORT | ENUM
    | TRY | CATCH | FINALLY | SWITCH | CASE | DEFAULT
    | BREAK | CONTINUE | STATIC | NEW
    ;

fieldName
    : memberName
    ;

declaration
    : playerDecl
    | variableDecl
    | arrayDecl
    ;

variableDecl
    : (type | VAR) IDENTIFIER ('=' expression)? ';'
    ;

type
    : (primitiveType | classRef) typeArgs?
    ;

primitiveType
    : INT | LONG | FLOAT | DOUBLE | BOOL | STRING_TYPE | CHAR_TYPE | VOID
    ;

typeArgs
    : '<' (typeArg (',' typeArg)*)? '>'
    ;

typeArg
    : '?' ('extends' type | SUPER type)?    # WildcardTypeArg
    | type                                  # RegularTypeArg
    ;

playerDecl
    : PLAYER IDENTIFIER '=' selector ';'
    ;

selector
    : '@a' | '@s' | '@r'
    | '@p' ('[' selectorArg (',' selectorArg)* ']')?
    | '@e' ('[' selectorArg (',' selectorArg)* ']')?
    ;

selectorArg
    : IDENTIFIER '=' value
    ;

value
    : NUMBER
    | STRING
    | range
    ;

range
    : NUMBER? '..' NUMBER?
    ;

// ★ 多维数组声明
arrayDecl
    : (type | VAR) IDENTIFIER ('[' expression? ']')+ ('=' arrayInitializer)? ';'
    ;

// ★ 支持嵌套初始化器
arrayInitializer
    : '{' (arrayElement (',' arrayElement)* ','?)? '}'
    ;

arrayElement
    : expression          # ArrayElementExpr
    | arrayInitializer    # ArrayElementInit
    ;

functionDef
    : annotation* returnType IDENTIFIER '(' paramList? ')' ('sche' '=' timeSpec)? block
    ;

annotation
    : '@' IDENTIFIER
    ;

returnType
    : type
    ;

paramList
    : param (',' param)*
    ;

param
    : type IDENTIFIER                    #NormalParam
    | IDENTIFIER '(' eventType ')'       #EventParam
    ;

eventType
    : IDENTIFIER
    | STRING
    ;

timeSpec
    : NUMBER timeUnit?
    | expression
    ;

// 不用字面量 's'/'t'/'ms'：ANTLR 会把它们提升为隐式 token，
// 导致普通标识符 s / t / ms 无法使用。这里按标识符解析后再校验。
timeUnit
    : IDENTIFIER
    ;

statement
    : playerDecl
    | variableDecl
    | arrayDecl
    | enumDef
    | tryStatement
    | switchStatement
    | breakStatement
    | continueStatement
    | assignment
    | ifStatement
    | forStatement
    | whileStatement
    | doWhileStatement
    | functionCall ';'
    | thisConstructorCall
    | superConstructorCall
    | returnStatement
    | expression ';'?
    | ';'
    | block
    ;

tryStatement
    : TRY block catchClause* finallyClause?
    ;

catchClause
    : CATCH '(' catchParams ')' block
    ;

catchParams
    : catchType IDENTIFIER    # TypedCatch
    | IDENTIFIER              # AnyCatch
    ;

catchType
    : IDENTIFIER ('.' IDENTIFIER)*
    ;

finallyClause
    : FINALLY block
    ;

switchStatement
    : SWITCH '(' expression ')' '{' switchCase* '}'
    ;

switchCase
    : CASE expression ':' statement*
    | DEFAULT ':' statement*
    ;

breakStatement    : BREAK ';' ;
continueStatement : CONTINUE ';' ;

block
    : '{' statement* '}'
    ;

lvalue
    : IDENTIFIER                         # IdentifierLvalue
    | lvalue '[' expression ']'          # ArrayLvalue
    | lvalue '.' memberName              # FieldLvalue
    ;

functionCall
    : IDENTIFIER '(' argumentList? ')'
    ;

thisConstructorCall
    : THIS '(' argumentList? ')' ';'
    ;

superConstructorCall
    : SUPER '(' argumentList? ')' ';'
    ;

assignment
    : lvalue assignmentOp expression ';'
    ;

assignNoSemi
    : lvalue assignmentOp expression
    ;

varDeclNoSemi
    : (type | VAR) IDENTIFIER ('=' expression)?
    ;

assignmentOp
    : '=' | '+=' | '-=' | '*=' | '/=' | '%='
    ;

ifStatement
    : IF '(' expression ')' statement (ELSE statement)?
    ;

forStatement
    : FOR '(' forInit? ';' forCondition? ';' forUpdate? ')' statement
    ;

forInit
    : varDeclNoSemi
    | assignNoSemi
    ;

forCondition
    : expression
    ;

forUpdate
    : assignNoSemi
    | expression
    ;
    
whileStatement
    : WHILE '(' expression ')' statement
    ;

doWhileStatement
    : DO statement WHILE '(' expression ')' ';'
    ;

returnStatement
    : RETURN expression? ';'
    ;

expression
    : logicalOr
    ;

logicalOr
    : logicalAnd ( '||' logicalAnd )*
    ;

logicalAnd
    : equality ( '&&' equality )*
    ;

equality
    : relational ( ('==' | '!=') relational )*
    ;

relational
    : additive ( ('<' | '>' | '<=' | '>=') additive )*
    ;

additive
    : multiplicative ( ('+' | '-') multiplicative )*
    ;

multiplicative
    : unary ( ('*' | '/' | '%') unary )*
    ;

unary
    : '(' primitiveType typeArgs? ')' unary     # PrimitiveCast
    | '(' classRef typeArgs ')' unary           # GenericCast
    | '(' classRef ')' castNoMinus              # ClassCast
    | ('!' | '-' | '~') unary                   # UnaryOp
    | INCREMENT lvalue                          # PreIncrement
    | DECREMENT lvalue                          # PreDecrement
    | postfix                                   # PostfixUnary
    ;

castNoMinus
    : '(' primitiveType typeArgs? ')' unary
    | '(' classRef typeArgs ')' unary
    | '(' classRef ')' castNoMinus
    | ('!' | '~') unary
    | postfix
    ;

postfix
    : primary ( '[' expression ']'
              | '(' argumentList? ')'
              | '.' memberName
              | INCREMENT
              | DECREMENT
              )*
    ;

primary
    : NUMBER
    | STRING
    | CHAR
    | TRUE
    | FALSE
    | NULL
    | IDENTIFIER
    | THIS
    | SUPER
    | placeholder
    | '(' expression ')'
    | arrayInitializer
    | selector
    | newExpr
    | lambdaExpr
    ;

lambdaExpr
    : IDENTIFIER '->' lambdaBody                              # SingleParamLambda
    | '(' lambdaParamList? ')' '->' lambdaBody                # ParenLambda
    ;

lambdaParamList
    : lambdaParam (',' lambdaParam)*
    ;

lambdaParam
    : type? IDENTIFIER
    ;

lambdaBody
    : block                                                   # BlockLambdaBody
    | expression                                              # ExprLambdaBody
    ;

newExpr
    : NEW classRef typeArgs? '(' argumentList? ')'
    ;

classRef
    : classSegment ('.' classSegment)*
    ;

classSegment
    : IDENTIFIER
    | PLAYER | WORLD | SERVER | BOSS
    ;

argumentList
    : expression (',' expression)*
    ;

placeholder
    : '$' placeholderType '(' argumentList? ')' '$'
    ;

placeholderType
    : PLAYER
    | WORLD
    | SERVER
    | BOSS
    | HAVEVAR
    ;

// ---------- 词法规则 ----------
VAR : 'var';
PLAYER : [pP]'layer';
WORLD : 'world';
SERVER : 'server';
BOSS : 'boss';
HAVEVAR : 'haveVar';
IMPORT : 'import';
ENUM   : 'enum';
INT : 'int';
LONG : 'long';
FLOAT : 'float';
DOUBLE : 'double';
BOOL : 'bool';
STRING_TYPE : 'string';
CHAR_TYPE : 'char';
VOID : 'void';
IF : 'if';
ELSE : 'else';
FOR : 'for';
WHILE : 'while';
DO : 'do';
RETURN : 'return';
TRY : 'try';
CATCH : 'catch';
FINALLY : 'finally';
SWITCH : 'switch';
CASE : 'case';
DEFAULT : 'default';
BREAK : 'break';
CONTINUE : 'continue';
TRUE : 'true';
FALSE : 'false';
NULL : 'null';
STATIC : 'static';
THIS : 'this';
SUPER : 'super';
INCREMENT : '++';
DECREMENT : '--';
NEW : 'new';
CHAR : '\'' ( '\\' . | ~['\\] ) '\'' ;
NUMBER
    : [0-9]+ ( '.' [0-9]+ )?
    ;

STRING : '"' ( '\\' . | ~["\\] )* '"' ;

IDENTIFIER
    : [a-zA-Z_] [a-zA-Z0-9_]*
    ;

COMMENT
    : '//' ~[\r\n]* -> skip
    ;

MULTILINE_COMMENT
    : '/*' .*? '*/' -> skip
    ;

WS
    : [ \t\r\n]+ -> skip
    ;